package dev.nexus;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.nexus.analysis.SqlText;
import dev.nexus.archive.ZipStructure;
import dev.nexus.domain.AnalysisLimits;
import dev.nexus.domain.AnalysisOptions;
import dev.nexus.domain.AnalysisResult;
import dev.nexus.domain.Dependency;
import dev.nexus.export.TextSanitizer;
import dev.nexus.testing.Fixtures;
import dev.nexus.testing.JarBuilder;
import java.io.ByteArrayOutputStream;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Cases raised by the independent review of the archive and export code. */
class ReviewRegressionTest {

    private static final byte[] END_SIGNATURE = {'P', 'K', 5, 6};

    @TempDir
    Path temp;

    @Test
    void endRecordSignatureThatDoesNotEndTheFileIsNotAccepted() {
        byte[] jar = Fixtures.simpleJar().build();
        ByteArrayOutputStream forged = new ByteArrayOutputStream();
        forged.writeBytes(Arrays.copyOf(jar, jar.length - 30));
        forged.writeBytes(END_SIGNATURE);
        forged.writeBytes(new byte[18]);
        forged.writeBytes(new byte[] {'x', 'x', 'x'});

        assertEquals(4, ZipStructure.declaredEntryCount(jar, jar.length));
        assertEquals(ZipStructure.NO_END_RECORD,
                ZipStructure.declaredEntryCount(forged.toByteArray(), forged.size()));
        AnalysisResult result = Fixtures.analyze(Fixtures.write(temp, "forged.jar", forged.toByteArray()));
        assertTrue(result.partial());
        assertTrue(Fixtures.hasDiagnostic(result, "ARCHIVE_TRUNCATED"));
    }

    @Test
    void entriesHiddenBehindABrokenLocalHeaderAreReported() {
        byte[] jar = Fixtures.simpleJar().build();
        int second = indexOf(jar, new byte[] {'P', 'K', 3, 4}, 4);
        jar[second + 2] = 0x7F;
        AnalysisResult result = Fixtures.analyze(Fixtures.write(temp, "hidden.jar", jar));

        assertTrue(result.partial(), "the stream reader stops silently; the count check must notice");
        assertTrue(Fixtures.hasDiagnostic(result, "ARCHIVE_ENTRY_COUNT_MISMATCH"));
        assertTrue(result.classes().isEmpty());
    }

    @Test
    void callSitesBeyondTheBudgetAreNeverAccumulated() {
        Path jar = Fixtures.write(temp, "boot.jar", Fixtures.bootJar().build());
        AnalysisResult result = Fixtures.analyze(jar,
                AnalysisOptions.defaults().withLimits(AnalysisLimits.defaults().withMaxCallEdges(3)));

        assertTrue(result.partial());
        assertEquals(3, result.callEdges().size());
        assertTrue(Fixtures.hasDiagnostic(result, "OUTPUT_TRUNCATED"));
    }

    @Test
    void duplicateManifestIsNotUsedAtAll() {
        byte[] jar = new JarBuilder()
                .manifest("Multi-Release: true")
                .add("META-INF/MANIFEST.MX", "Manifest-Version: 1.0\r\n\r\n")
                .add("mr/Greeter.class", Fixtures.syntheticClass("mr/Greeter", "BASE"))
                .add("META-INF/versions/21/mr/Greeter.class", Fixtures.syntheticClass("mr/Greeter", "V21"))
                .build();
        jar = Fixtures.replaceAscii(jar, "META-INF/MANIFEST.MX", "META-INF/MANIFEST.MF");
        AnalysisResult result = Fixtures.analyze(Fixtures.write(temp, "two-manifests.jar", jar));

        assertTrue(result.partial());
        assertNull(result.artifact().manifest());
        assertFalse(result.artifact().multiRelease());
        assertEquals("BASE", Fixtures.classNamed(result, "mr.Greeter").fields().get(0).name());
    }

    @Test
    void duplicateNestedLibraryContributesNeitherInventoryNorClasses() {
        byte[] jar = new JarBuilder()
                .manifest()
                .add("BOOT-INF/lib/acme-core-1.4.2.jar", Fixtures.libraryWithPom())
                .add("BOOT-INF/lib/acme-core-1.4.3.jar", Fixtures.libraryWithoutPom("other/Thing"))
                .add("BOOT-INF/classes/mr/Only.class", Fixtures.syntheticClass("mr/Only", "ONLY"))
                .build();
        jar = Fixtures.replaceAscii(jar, "acme-core-1.4.3.jar", "acme-core-1.4.2.jar");
        AnalysisResult result = Fixtures.analyze(Fixtures.write(temp, "two-libs.jar", jar),
                AnalysisOptions.defaults().withIncludeLibs(true));

        assertTrue(result.partial());
        assertTrue(Fixtures.hasDiagnostic(result, "DUPLICATE_ENTRY"));
        assertEquals(List.of("mr.Only"), Fixtures.classNames(result));
        assertTrue(result.dependencies().stream().noneMatch(d -> d.role().equals(Dependency.NESTED_LIBRARY)));
    }

    @Test
    void manifestAttributeNamesAreCaseInsensitive() {
        byte[] jar = new JarBuilder()
                .manifest("multi-release: true", "class-path: lib/helper-3.1.jar")
                .add("mr/Greeter.class", Fixtures.syntheticClass("mr/Greeter", "BASE"))
                .add("META-INF/versions/21/mr/Greeter.class", Fixtures.syntheticClass("mr/Greeter", "V21"))
                .build();
        AnalysisResult result = Fixtures.analyze(Fixtures.write(temp, "lowercase.jar", jar));

        assertTrue(result.artifact().multiRelease());
        assertEquals("V21", Fixtures.classNamed(result, "mr.Greeter").fields().get(0).name());
        assertEquals(1, result.dependencies().size());
        assertFalse(result.partial());
    }

    @Test
    void truncatedNestedLibraryIsFlagged() {
        byte[] library = Fixtures.libraryWithPom();
        byte[] jar = new JarBuilder()
                .manifest()
                .add("BOOT-INF/lib/cut-1.0.jar", Arrays.copyOf(library, library.length - 30))
                .build();
        AnalysisResult result = Fixtures.analyze(Fixtures.write(temp, "cut-lib.jar", jar));

        assertTrue(result.partial());
        assertTrue(Fixtures.hasDiagnostic(result, "NESTED_ARCHIVE_INCONSISTENT"));
    }

    @Test
    void sqlRedactionCoversNumbersAndUnterminatedLiterals() {
        assertEquals("SELECT name FROM people WHERE ssn = <redacted> AND pin=<redacted> LIMIT <redacted>",
                SqlText.redact("SELECT name FROM people WHERE ssn = 123456789 AND pin=1234 LIMIT 10"));
        assertEquals("SELECT a FROM t WHERE password='<redacted>'",
                SqlText.redact("SELECT a FROM t WHERE password='abc def"));
        assertEquals("SELECT col1 FROM t2 WHERE x = ?", SqlText.redact("SELECT col1 FROM t2 WHERE x = ?"));
    }

    @Test
    void sanitizerExposesDisguisingCharactersAndBlocksAutolinks() {
        assertEquals("evil\\u202Etxt.exe", TextSanitizer.visible("evil‮txt.exe"));
        assertEquals("a\\u200Bb", TextSanitizer.visible("a​b"));
        assertEquals("www\\.evil.example", TextSanitizer.markdown("www.evil.example"));
        assertEquals("user\\@evil.example", TextSanitizer.markdown("user@evil.example"));
    }

    private static int indexOf(byte[] data, byte[] pattern, int from) {
        for (int i = from; i <= data.length - pattern.length; i++) {
            if (Arrays.equals(data, i, i + pattern.length, pattern, 0, pattern.length)) {
                return i;
            }
        }
        throw new AssertionError("pattern not found");
    }
}
