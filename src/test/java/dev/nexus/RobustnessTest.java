package dev.nexus;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.nexus.application.InputRejectedException;
import dev.nexus.cli.NexusCli;
import dev.nexus.domain.AnalysisLimits;
import dev.nexus.domain.AnalysisOptions;
import dev.nexus.domain.AnalysisResult;
import dev.nexus.domain.ClassInfo;
import dev.nexus.domain.Dependency;
import dev.nexus.domain.Diagnostic;
import dev.nexus.domain.EvidenceStatus;
import dev.nexus.testing.Fixtures;
import dev.nexus.testing.JarBuilder;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RobustnessTest {

    @TempDir
    Path temp;

    @Test
    void t05_filesThatAreNotArchivesAreRejected() {
        Path text = Fixtures.write(temp, "not-a-jar.jar", "this is plain text".getBytes(StandardCharsets.UTF_8));
        Path empty = Fixtures.write(temp, "empty.jar", new byte[0]);
        Path onlyMagic = Fixtures.write(temp, "broken.class", new byte[] {(byte) 0xCA, (byte) 0xFE, (byte) 0xBA,
                (byte) 0xBE, 0, 0, 0, 65, 0, 1});

        assertThrows(InputRejectedException.class, () -> Fixtures.analyze(text));
        assertThrows(InputRejectedException.class, () -> Fixtures.analyze(empty));
        assertThrows(InputRejectedException.class, () -> Fixtures.analyze(onlyMagic));
        assertThrows(InputRejectedException.class, () -> Fixtures.analyze(temp.resolve("missing.jar")));
        assertThrows(InputRejectedException.class, () -> Fixtures.analyze(temp));
    }

    @Test
    void t05_archiveCutInCentralDirectoryIsPartial() {
        byte[] jar = Fixtures.simpleJar().build();
        Path cut = Fixtures.write(temp, "cut-tail.jar", Arrays.copyOf(jar, jar.length - 30));
        AnalysisResult result = Fixtures.analyze(cut);

        assertTrue(result.partial());
        assertTrue(Fixtures.hasDiagnostic(result, "ARCHIVE_TRUNCATED"));
        assertEquals(3, result.classes().size());
    }

    @Test
    void t05_archiveCutInsideEntryDataIsPartialOrRejectedButNeverComplete() {
        byte[] jar = Fixtures.simpleJar().build();
        for (int percent : new int[] {5, 30, 60, 85}) {
            Path cut = Fixtures.write(temp, "cut-" + percent + ".jar", Arrays.copyOf(jar, jar.length * percent / 100));
            try {
                AnalysisResult result = Fixtures.analyze(cut);
                assertTrue(result.partial(), "cut at " + percent + "% must not look complete");
                assertTrue(Fixtures.hasDiagnostic(result, "ARCHIVE_TRUNCATED"));
            } catch (InputRejectedException expected) {
                assertFalse(expected.getMessage().isBlank());
            }
        }
    }

    @Test
    void t05_corruptClassBetweenValidOnesIsIsolated() {
        byte[] junk = new byte[64];
        Arrays.fill(junk, (byte) 0x7F);
        junk[0] = (byte) 0xCA;
        junk[1] = (byte) 0xFE;
        junk[2] = (byte) 0xBA;
        junk[3] = (byte) 0xBE;
        Path jar = Fixtures.write(temp, "corrupt.jar", new JarBuilder()
                .manifest()
                .fixtureClass("", Fixtures.SHAPE)
                .add("fixtures/simple/Broken.class", junk)
                .add("fixtures/simple/NoMagic.class", "not a class at all")
                .fixtureClass("", Fixtures.CIRCLE)
                .build());
        AnalysisResult result = Fixtures.analyze(jar);

        assertTrue(result.partial());
        assertEquals(List.of("fixtures.simple.Circle", "fixtures.simple.Shape"), Fixtures.classNames(result));
        assertEquals(Set.of("fixtures/simple/Broken.class", "fixtures/simple/NoMagic.class"),
                Fixtures.diagnostics(result, "CLASS_PARSE_FAILED").stream().map(Diagnostic::entry)
                        .collect(Collectors.toSet()));
    }

    @Test
    void t06_hostileAndDuplicateEntryNamesAreDiagnosedAndNeverWritten() throws IOException {
        byte[] circle = Fixtures.classBytes(Fixtures.CIRCLE);
        byte[] jar = new JarBuilder()
                .manifest()
                .fixtureClass("", Fixtures.SHAPE)
                .add("../evil.class", circle)
                .add("/abs/Evil.class", circle)
                .add("dir\\Win.class", circle)
                .add("C:/x/Y.class", circle)
                .add("a/./B.class", circle)
                .add("fixtures/simple/Circle.class", circle)
                .add("fixtures/simple/Circl2.class", circle)
                .build();
        jar = Fixtures.replaceAscii(jar, "fixtures/simple/Circl2.class", "fixtures/simple/Circle.class");
        Path work = Files.createDirectories(temp.resolve("work"));
        Path file = Fixtures.write(work, "hostile.jar", jar);

        AnalysisResult result = Fixtures.analyze(file);
        assertTrue(result.partial());
        assertEquals(Set.of("../evil.class", "/abs/Evil.class", "dir\\Win.class", "C:/x/Y.class", "a/./B.class"),
                Fixtures.diagnostics(result, "UNSAFE_ENTRY_NAME").stream().map(Diagnostic::entry)
                        .collect(Collectors.toSet()));
        assertEquals(List.of("fixtures/simple/Circle.class"),
                Fixtures.diagnostics(result, "DUPLICATE_ENTRY").stream().map(Diagnostic::entry).toList());
        assertEquals(List.of("fixtures.simple.Shape"), Fixtures.classNames(result));

        Path out = work.resolve("out");
        StringWriter stdout = new StringWriter();
        StringWriter stderr = new StringWriter();
        int code = NexusCli.run(new String[] {"analyze", file.toString(), "--out", out.toString()},
                new PrintWriter(stdout), new PrintWriter(stderr));
        assertEquals(NexusCli.EXIT_PARTIAL, code, stderr.toString());
        try (Stream<Path> tree = Files.walk(temp)) {
            Set<String> files = tree.filter(Files::isRegularFile)
                    .map(p -> temp.relativize(p).toString().replace('\\', '/')).collect(Collectors.toSet());
            assertEquals(Set.of("work/hostile.jar", "work/out/nexus-report.json", "work/out/nexus-report.md",
                    "work/out/nexus-callgraph.graphml"), files);
        }
    }

    @Test
    void t06_sameClassDefinedByTwoEntriesIsNotResolvedArbitrarily() {
        Path jar = Fixtures.write(temp, "twice.jar", new JarBuilder()
                .manifest()
                .add("a/Circle.class", Fixtures.classBytes(Fixtures.CIRCLE))
                .add("b/Circle.class", Fixtures.classBytes(Fixtures.CIRCLE))
                .fixtureClass("", Fixtures.SHAPE)
                .build());
        AnalysisResult result = Fixtures.analyze(jar);

        assertTrue(result.partial());
        assertEquals(2, Fixtures.diagnostics(result, "DUPLICATE_CLASS").size());
        assertEquals(List.of("fixtures.simple.Shape"), Fixtures.classNames(result));
    }

    @Test
    void t07_inputSizeLimitRejectsTheFile() {
        Path jar = Fixtures.write(temp, "simple.jar", Fixtures.simpleJar().build());
        AnalysisOptions options = limits(AnalysisLimits.defaults().withMaxInputBytes(100));
        assertThrows(InputRejectedException.class, () -> Fixtures.analyze(jar, options));
    }

    @Test
    void t07_entryCountLimitStopsReading() {
        Path jar = Fixtures.write(temp, "simple.jar", Fixtures.simpleJar().build());
        AnalysisResult result = Fixtures.analyze(jar, limits(AnalysisLimits.defaults().withMaxEntries(2)));

        assertTrue(result.partial());
        assertTrue(Fixtures.hasDiagnostic(result, "LIMIT_ENTRIES"));
        assertEquals(List.of("fixtures.simple.Shape"), Fixtures.classNames(result));
    }

    @Test
    void t07_totalBytesLimitStopsReading() {
        Path jar = Fixtures.write(temp, "simple.jar", Fixtures.simpleJar().build());
        long shapeSize = Fixtures.classBytes(Fixtures.SHAPE).length;
        AnalysisResult result = Fixtures.analyze(jar,
                limits(AnalysisLimits.defaults().withMaxTotalBytes(shapeSize + 200)));

        assertTrue(result.partial());
        assertTrue(Fixtures.hasDiagnostic(result, "LIMIT_TOTAL_BYTES"));
        assertEquals(List.of("fixtures.simple.Shape"), Fixtures.classNames(result));
    }

    @Test
    void t07_perEntryLimitSkipsOnlyTheLargeEntry() {
        Path jar = Fixtures.write(temp, "simple.jar", Fixtures.simpleJar().build());
        long shapeSize = Fixtures.classBytes(Fixtures.SHAPE).length;
        AnalysisResult result = Fixtures.analyze(jar,
                limits(AnalysisLimits.defaults().withMaxEntryBytes(shapeSize)));

        assertTrue(result.partial());
        assertEquals(2, Fixtures.diagnostics(result, "ENTRY_TOO_LARGE").size());
        assertEquals(List.of("fixtures.simple.Shape"), Fixtures.classNames(result));
    }

    @Test
    void t07_nestedDepthZeroLeavesLibrariesUnopened() {
        Path jar = Fixtures.write(temp, "boot.jar", Fixtures.bootJar().build());
        AnalysisResult result = Fixtures.analyze(jar, limits(AnalysisLimits.defaults().withMaxNestedDepth(0))
                .withIncludeLibs(true));

        assertTrue(result.partial());
        assertEquals(4, Fixtures.diagnostics(result, "NESTED_DEPTH_EXCEEDED").size());
        assertTrue(result.classes().stream().map(ClassInfo::name).noneMatch(n -> n.equals("com.acme.core.Engine")));
        Dependency acme = result.dependencies().stream().filter(d -> "acme-core-1.4.2.jar".equals(d.name()))
                .findFirst().orElseThrow();
        assertEquals(EvidenceStatus.INFERRED, acme.coordinatesStatus());
        assertNull(acme.groupId());
        assertFalse(acme.classesAnalyzed());
    }

    @Test
    void t07_archivesInsideLibrariesAreNotOpened() {
        byte[] library = new JarBuilder()
                .manifest()
                .add("deep/inner-1.0.jar", Fixtures.libraryWithoutPom("deep/Inner"))
                .add("outer/Outer.class", Fixtures.syntheticClass("outer/Outer", "OUTER"))
                .build();
        Path jar = Fixtures.write(temp, "nested.jar", new JarBuilder()
                .manifest()
                .add("BOOT-INF/lib/outer-1.0.jar", library)
                .build());
        AnalysisResult result = Fixtures.analyze(jar, AnalysisOptions.defaults().withIncludeLibs(true));

        assertTrue(result.partial());
        assertEquals(List.of("BOOT-INF/lib/outer-1.0.jar"),
                Fixtures.diagnostics(result, "NESTED_DEPTH_EXCEEDED").stream().map(Diagnostic::entry).toList());
        assertEquals(List.of("outer.Outer"), Fixtures.classNames(result));
    }

    @Test
    void t07_nestedLibraryOverItsSizeLimitIsListedButNotRead() {
        Path jar = Fixtures.write(temp, "boot.jar", Fixtures.bootJar().build());
        AnalysisResult result = Fixtures.analyze(jar, limits(AnalysisLimits.defaults().withMaxNestedJarBytes(10)));

        assertTrue(result.partial());
        assertEquals(4, Fixtures.diagnostics(result, "ENTRY_TOO_LARGE").size());
        assertTrue(result.dependencies().stream().filter(d -> d.role().equals(Dependency.NESTED_LIBRARY))
                .allMatch(d -> d.sha256() == null && d.sizeBytes() == null));
    }

    @Test
    void t07_exhaustedTimeBudgetStopsReading() {
        Path jar = Fixtures.write(temp, "simple.jar", Fixtures.simpleJar().build());
        AnalysisResult result = Fixtures.analyze(jar, limits(AnalysisLimits.defaults().withTimeBudgetMillis(0)));

        assertTrue(result.partial());
        assertTrue(Fixtures.hasDiagnostic(result, "TIME_BUDGET_EXCEEDED"));
        assertTrue(result.classes().isEmpty());
    }

    @Test
    void t07_outputLimitsTruncateAndFlagTheResult() {
        Path jar = Fixtures.write(temp, "boot.jar", Fixtures.bootJar().build());
        AnalysisResult result = Fixtures.analyze(jar,
                limits(AnalysisLimits.defaults().withMaxFindings(2).withMaxCallEdges(3).withMaxDiagnostics(1)));

        assertTrue(result.partial());
        assertEquals(2, result.findings().size());
        assertEquals(3, result.callEdges().size());
        assertTrue(Fixtures.hasDiagnostic(result, "DIAGNOSTICS_TRUNCATED"));
    }

    @Test
    void t13_staticInitializerOfAnalyzedClassNeverRuns() throws IOException {
        Path marker = Path.of(System.getProperty("java.io.tmpdir"), "nexus-t13-side-effect.marker");
        Files.deleteIfExists(marker);
        Path jar = Fixtures.write(temp, "boot.jar", Fixtures.bootJar().build());

        AnalysisResult result = Fixtures.analyze(jar, AnalysisOptions.defaults().withIncludeLibs(true));

        ClassInfo hazard = Fixtures.classNamed(result, "fixtures.hazard.SideEffect");
        assertTrue(hazard.methods().stream().anyMatch(m -> m.name().equals("<clinit>")));
        assertFalse(Files.exists(marker), "the analyzed class was initialized");
    }

    private static AnalysisOptions limits(AnalysisLimits limits) {
        return AnalysisOptions.defaults().withLimits(limits);
    }
}
