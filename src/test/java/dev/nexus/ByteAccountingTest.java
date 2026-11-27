package dev.nexus;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.nexus.domain.AnalysisLimits;
import dev.nexus.domain.AnalysisOptions;
import dev.nexus.domain.AnalysisResult;
import dev.nexus.domain.Dependency;
import dev.nexus.domain.Diagnostic;
import dev.nexus.testing.Fixtures;
import dev.nexus.testing.JarBuilder;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Entries that the scanner skips still have to be read through the byte counter: each case hides a payload in one
 * kind of skipped entry and expects the cumulative limit to notice it.
 */
class ByteAccountingTest {

    private static final byte[] PAYLOAD = new byte[200_000];
    private static final AnalysisLimits TIGHT = AnalysisLimits.defaults().withMaxTotalBytes(50_000);

    @TempDir
    Path temp;

    @Test
    void skippedTopLevelEntriesAreCounted() {
        assertLimitHit("unsafe", new JarBuilder().manifest().add("../escape.bin", PAYLOAD).build(), TIGHT);
        assertLimitHit("module", new JarBuilder().manifest().add("module-info.class", PAYLOAD).build(), TIGHT);
        assertLimitHit("other", new JarBuilder().manifest().add("notes.txt", PAYLOAD).build(), TIGHT);
        assertLimitHit("duplicate", Fixtures.replaceAscii(
                new JarBuilder().manifest().add("a.txt", "x").add("b.txt", PAYLOAD).build(), "b.txt", "a.txt"),
                TIGHT);
    }

    @Test
    void remainderOfAnOversizedEntryIsCounted() {
        assertLimitHit("oversized", new JarBuilder().manifest().add("big/Big.class", PAYLOAD).build(),
                TIGHT.withMaxEntryBytes(1_000));
    }

    @Test
    void skippedEntriesInsideALibraryAreCounted() {
        assertLimitHit("unsafe", inLibrary(new JarBuilder().add("../escape.bin", PAYLOAD).build()), TIGHT);
        assertLimitHit("deeper", inLibrary(new JarBuilder().add("deeper.jar", PAYLOAD).build()), TIGHT);
        assertLimitHit("class", inLibrary(new JarBuilder().add("lib/Thing.class", PAYLOAD).build()), TIGHT);
        assertLimitHit("other", inLibrary(new JarBuilder().add("notes.txt", PAYLOAD).build()), TIGHT);
        assertLimitHit("duplicate", inLibrary(Fixtures.replaceAscii(
                new JarBuilder().add("a.txt", "x").add("b.txt", PAYLOAD).build(), "b.txt", "a.txt")), TIGHT);
    }

    @Test
    void totalExactlyAtTheLimitIsAccepted() {
        byte[] jar = new JarBuilder().add("notes.txt", new byte[1_000]).build();
        Path file = Fixtures.write(temp, "exact.jar", jar);

        assertFalse(Fixtures.hasDiagnostic(Fixtures.analyze(file, options(TIGHT.withMaxTotalBytes(1_000))),
                "LIMIT_TOTAL_BYTES"));
        assertTrue(Fixtures.hasDiagnostic(Fixtures.analyze(file, options(TIGHT.withMaxTotalBytes(999))),
                "LIMIT_TOTAL_BYTES"));
    }

    @Test
    void duplicatedLibraryIsWithdrawnWithoutTouchingTheOthers() {
        byte[] library = new JarBuilder().manifest().build();
        byte[] jar = Fixtures.replaceAscii(new JarBuilder().manifest()
                .add("BOOT-INF/lib/a-1.jar", library)
                .add("BOOT-INF/lib/b-1.jar", library)
                .add("BOOT-INF/lib/c-1.jar", library)
                .build(), "c-1.jar", "b-1.jar");
        AnalysisResult result = Fixtures.analyze(Fixtures.write(temp, "dup-lib.jar", jar));

        assertEquals(List.of("BOOT-INF/lib/b-1.jar"),
                Fixtures.diagnostics(result, "DUPLICATE_ENTRY").stream().map(Diagnostic::entry).toList());
        assertEquals(List.of("BOOT-INF/lib/a-1.jar"), result.dependencies().stream()
                .filter(d -> d.role().equals(Dependency.NESTED_LIBRARY)).map(Dependency::entry).toList());
    }

    @Test
    void duplicateInsideALibraryIsReportedWithItsFullPath() {
        byte[] library = Fixtures.replaceAscii(
                new JarBuilder().add("a.txt", "x").add("b.txt", "y").add("c.txt", "z").build(), "b.txt", "a.txt");
        AnalysisResult result = Fixtures.analyze(Fixtures.write(temp, "dup-inner.jar", inLibrary(library)));

        assertEquals(List.of("BOOT-INF/lib/hidden-1.0.jar!/a.txt"),
                Fixtures.diagnostics(result, "DUPLICATE_ENTRY").stream().map(Diagnostic::entry).toList());
    }

    @Test
    void duplicatedPomPropertiesIsWithdrawnWithoutTouchingTheOthers() {
        byte[] jar = Fixtures.replaceAscii(new JarBuilder().manifest()
                .add("META-INF/maven/g/a/pom.properties", "groupId=g\nartifactId=a\nversion=1\n")
                .add("META-INF/maven/g/b/pom.properties", "groupId=g\nartifactId=b\nversion=1\n")
                .add("META-INF/maven/g/c/pom.properties", "groupId=g\nartifactId=c\nversion=1\n")
                .build(), "g/c/pom.properties", "g/b/pom.properties");
        AnalysisResult result = Fixtures.analyze(Fixtures.write(temp, "dup-pom.jar", jar));

        assertEquals(List.of("META-INF/maven/g/b/pom.properties"),
                Fixtures.diagnostics(result, "DUPLICATE_ENTRY").stream().map(Diagnostic::entry).toList());
        assertEquals(List.of("META-INF/maven/g/a/pom.properties"), result.dependencies().stream()
                .filter(d -> d.role().equals(Dependency.EMBEDDED_COORDINATES)).map(Dependency::entry).toList());
    }

    @Test
    void archivesInsideALibraryAreCountedInTheDiagnostic() {
        byte[] library = new JarBuilder().add("one.jar", "x").add("two.jar", "y").build();
        AnalysisResult result = Fixtures.analyze(Fixtures.write(temp, "deep.jar", inLibrary(library)));

        List<Diagnostic> deeper = Fixtures.diagnostics(result, "NESTED_DEPTH_EXCEEDED");
        assertEquals(1, deeper.size());
        assertTrue(deeper.get(0).message().startsWith("2 archives nested"), deeper.get(0).message());
    }

    @Test
    void streamThatBreaksInsideAnEntryIsReportedWithTheCause() {
        byte[] noise = new byte[8_000];
        new Random(7).nextBytes(noise);
        byte[] jar = new JarBuilder().manifest().fixtureClass("", Fixtures.SHAPE).add("noise.bin", noise).build();
        Path cut = Fixtures.write(temp, "broken.jar", Arrays.copyOf(jar, jar.length - 4_000));
        AnalysisResult result = Fixtures.analyze(cut);

        assertTrue(result.partial());
        List<Diagnostic> failures = Fixtures.diagnostics(result, "ARCHIVE_READ_FAILED");
        assertEquals(1, failures.size());
        assertTrue(failures.get(0).message().matches(".*\\(\\w+Exception\\).*"), failures.get(0).message());
        assertEquals(List.of("fixtures.simple.Shape"), Fixtures.classNames(result));
    }

    @Test
    void libraryThatBreaksInsideAnEntryIsReportedAndTheOuterScanGoesOn() {
        byte[] noise = new byte[8_000];
        new Random(11).nextBytes(noise);
        byte[] library = new JarBuilder().add("noise.bin", noise).build();
        byte[] jar = new JarBuilder().manifest()
                .add("BOOT-INF/lib/cut-1.0.jar", Arrays.copyOf(library, library.length - 4_000))
                .fixtureClass("BOOT-INF/classes/", Fixtures.SHAPE)
                .build();
        AnalysisResult result = Fixtures.analyze(Fixtures.write(temp, "cut-lib.jar", jar));

        assertTrue(result.partial());
        List<Diagnostic> unreadable = Fixtures.diagnostics(result, "NESTED_ARCHIVE_UNREADABLE");
        assertEquals(List.of("BOOT-INF/lib/cut-1.0.jar"), unreadable.stream().map(Diagnostic::entry).toList());
        assertTrue(unreadable.get(0).message().contains("Exception"), unreadable.get(0).message());
        assertFalse(Fixtures.hasDiagnostic(result, "NESTED_ARCHIVE_INCONSISTENT"));
        assertEquals(List.of("fixtures.simple.Shape"), Fixtures.classNames(result));
    }

    private static byte[] inLibrary(byte[] library) {
        return new JarBuilder().manifest().add("BOOT-INF/lib/hidden-1.0.jar", library).build();
    }

    private static AnalysisOptions options(AnalysisLimits limits) {
        return AnalysisOptions.defaults().withLimits(limits);
    }

    private void assertLimitHit(String label, byte[] jar, AnalysisLimits limits) {
        AnalysisResult result = Fixtures.analyze(Fixtures.write(temp, label + ".jar", jar), options(limits));

        assertTrue(result.partial(), label);
        assertTrue(Fixtures.hasDiagnostic(result, "LIMIT_TOTAL_BYTES"), label);
    }
}
