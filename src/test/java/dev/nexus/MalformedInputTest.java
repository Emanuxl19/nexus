package dev.nexus;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.nexus.domain.AnalysisLimits;
import dev.nexus.domain.AnalysisOptions;
import dev.nexus.domain.AnalysisResult;
import dev.nexus.domain.AnnotationInfo;
import dev.nexus.domain.ClassInfo;
import dev.nexus.domain.Dependency;
import dev.nexus.domain.Diagnostic;
import dev.nexus.domain.TypeName;
import dev.nexus.testing.Fixtures;
import dev.nexus.testing.JarBuilder;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Malformed metadata, hostile nested archives and unusual class content, each ending in an explicit diagnostic. */
class MalformedInputTest {

    private static final String RICH_USER = "fixtures/meta/RichUser";

    @TempDir
    Path temp;

    @Test
    void classEntriesWithABrokenHeaderAreSkippedOneByOne() {
        byte[] valid = Fixtures.classBytes(Fixtures.SHAPE);
        JarBuilder jar = new JarBuilder().manifest().fixtureClass("", Fixtures.CIRCLE)
                .add("bad/Short.class", new byte[] {(byte) 0xCA, (byte) 0xFE, (byte) 0xBA, (byte) 0xBE, 0, 0})
                .add("bad/Truncated.class", Arrays.copyOf(valid, valid.length / 2));
        for (int index = 0; index < 4; index++) {
            byte[] wrongMagic = valid.clone();
            wrongMagic[index] = 0;
            jar.add("bad/Magic" + index + ".class", wrongMagic);
        }
        byte[] futureVersion = valid.clone();
        futureVersion[6] = 0;
        futureVersion[7] = 99;
        jar.add("bad/Future.class", futureVersion);

        AnalysisResult result = Fixtures.analyze(Fixtures.write(temp, "broken.jar", jar.build()));

        assertTrue(result.partial());
        assertEquals(List.of("fixtures.simple.Circle"), Fixtures.classNames(result));
        List<Diagnostic> failures = Fixtures.diagnostics(result, "CLASS_PARSE_FAILED");
        assertEquals(7, failures.size());
        assertTrue(failures.stream().anyMatch(d -> d.entry().equals("bad/Future.class")
                && d.message().contains("major version 99 is not supported")));
        assertTrue(failures.stream().anyMatch(d -> d.entry().equals("bad/Magic2.class")
                && d.message().contains("magic number")));
    }

    @Test
    void annotationValuesOfEveryShapeAreConverted() {
        Path jar = Fixtures.write(temp, "rich.jar", new JarBuilder().manifest()
                .fixtureClass("", RICH_USER).fixtureClass("", "fixtures/meta/Rich").build());
        AnalysisResult result = Fixtures.analyze(jar);

        assertFalse(result.partial());
        ClassInfo user = Fixtures.classNamed(result, "fixtures.meta.RichUser");
        AnnotationInfo rich = user.annotations().stream()
                .filter(a -> a.typeName().equals("fixtures.meta.Rich")).findFirst().orElseThrow();
        assertEquals(List.of(1, 2, 3), rich.values().get("numbers"));
        assertEquals("x", rich.values().get("letter"));
        assertEquals(new TypeName("java.lang.String"), rich.values().get("type"));
        assertEquals(List.of("a", "b"), rich.values().get("names"));
        assertTrue(String.valueOf(rich.values().get("state")).contains("BLOCKED"));
        assertTrue(String.valueOf(rich.values().get("nested")).contains("9"));
        assertTrue(user.referencedTypes().contains("java.util.ArrayList"));
    }

    @Test
    void unreadableMetadataIsReportedAndNotUsed() {
        Path jar = Fixtures.write(temp, "meta.jar", new JarBuilder()
                .add("META-INF/MANIFEST.MF", "this line has no colon\n")
                .add("META-INF/maven/g/bad/pom.properties", "version=\\uZZZZ\n")
                .add("META-INF/maven/g/blank/pom.properties", "groupId=g\nartifactId=  \n")
                .add("module-info.class", new byte[] {1})
                .add("WEB-INF/web.xml", "<web-app/>")
                .add("empty-dir/", new byte[0])
                .fixtureClass("", Fixtures.SHAPE)
                .build());
        AnalysisResult result = Fixtures.analyze(jar);

        assertTrue(result.partial());
        assertTrue(Fixtures.hasDiagnostic(result, "MANIFEST_UNREADABLE"));
        assertTrue(Fixtures.hasDiagnostic(result, "POM_PROPERTIES_UNREADABLE"));
        assertTrue(Fixtures.hasDiagnostic(result, "MODULE_DESCRIPTOR_NOT_ANALYZED"));
        assertNull(result.artifact().manifest());
        assertEquals(List.of("fixtures.simple.Shape"), Fixtures.classNames(result));
    }

    @Test
    void oversizedMetadataIsNotRead() {
        Path jar = Fixtures.write(temp, "big-meta.jar", new JarBuilder()
                .manifest("Implementation-Title: a title longer than the limit")
                .add("META-INF/maven/g/a/pom.properties", "groupId=g\nartifactId=a\nversion=1\n")
                .build());
        AnalysisResult result = Fixtures.analyze(jar,
                AnalysisOptions.defaults().withLimits(AnalysisLimits.defaults().withMaxEntryBytes(10)));

        assertTrue(result.partial());
        assertEquals(List.of("META-INF/MANIFEST.MF", "META-INF/maven/g/a/pom.properties"),
                Fixtures.diagnostics(result, "ENTRY_TOO_LARGE").stream().map(Diagnostic::entry).sorted().toList());
        assertNull(result.artifact().manifest());
    }

    @Test
    void hostileEntriesInsideANestedLibraryAreSkippedWithTheirFullPath() {
        byte[] library = new JarBuilder()
                .add("lib/", new byte[0])
                .add("META-INF/maven/g/a/pom.properties", "groupId=g\nartifactId=a\nversion=1\n")
                .add("META-INF/maven/g/b/pom.properties", "version=\\uZZZZ\n")
                .add("../escape.class", Fixtures.classBytes(Fixtures.CIRCLE))
                .fixtureClass("", Fixtures.SHAPE)
                .add("deeper.jar", new JarBuilder().manifest().build())
                .add("notes.txt", "text")
                .build();
        Path jar = Fixtures.write(temp, "boot.jar", new JarBuilder().manifest()
                .add("BOOT-INF/lib/hostile-1.0.jar", library)
                .add("BOOT-INF/lib/garbage-1.0.jar", "definitely not a zip archive")
                .build());
        AnalysisResult result = Fixtures.analyze(jar, AnalysisOptions.defaults().withIncludeLibs(true));

        assertTrue(result.partial());
        assertEquals(List.of("BOOT-INF/lib/hostile-1.0.jar!/../escape.class"),
                Fixtures.diagnostics(result, "UNSAFE_ENTRY_NAME").stream().map(Diagnostic::entry).toList());
        assertEquals(List.of("BOOT-INF/lib/garbage-1.0.jar"),
                Fixtures.diagnostics(result, "NESTED_ARCHIVE_UNREADABLE").stream().map(Diagnostic::entry).toList());
        assertEquals(List.of("BOOT-INF/lib/hostile-1.0.jar"),
                Fixtures.diagnostics(result, "NESTED_DEPTH_EXCEEDED").stream().map(Diagnostic::entry).toList());
        assertTrue(Fixtures.hasDiagnostic(result, "POM_PROPERTIES_UNREADABLE"));
        assertEquals(List.of("fixtures.simple.Shape"), Fixtures.classNames(result));
        Dependency hostile = result.dependencies().stream()
                .filter(d -> "BOOT-INF/lib/hostile-1.0.jar".equals(d.entry())).findFirst().orElseThrow();
        assertEquals("g", hostile.groupId());
        assertEquals("a", hostile.artifactId());
    }

    @Test
    void nestedLibrariesAreListedButNotOpenedWhenDepthIsZero() {
        Path jar = Fixtures.write(temp, "boot.jar", Fixtures.bootJar().build());
        AnalysisResult result = Fixtures.analyze(jar, AnalysisOptions.defaults().withIncludeLibs(true)
                .withLimits(AnalysisLimits.defaults().withMaxNestedDepth(0)));

        assertTrue(result.partial());
        assertFalse(Fixtures.diagnostics(result, "NESTED_DEPTH_EXCEEDED").isEmpty());
        assertTrue(result.dependencies().stream().filter(d -> d.role().equals(Dependency.NESTED_LIBRARY))
                .allMatch(d -> d.sha256() != null));
    }

    @Test
    void emptyNestedArchiveIsAcceptedWithoutClasses() {
        Path jar = Fixtures.write(temp, "boot.jar", new JarBuilder().manifest()
                .add("BOOT-INF/lib/empty-1.0.jar", new JarBuilder().build())
                .build());
        AnalysisResult result = Fixtures.analyze(jar, AnalysisOptions.defaults().withIncludeLibs(true));

        assertFalse(result.partial());
        assertTrue(result.classes().isEmpty());
        assertTrue(result.dependencies().stream().anyMatch(d -> "BOOT-INF/lib/empty-1.0.jar".equals(d.entry())));
    }

    @Test
    void contentOfADirectoryEntryCountsAgainstTheByteLimit() {
        Path jar = Fixtures.write(temp, "dir-payload.jar", new JarBuilder().manifest()
                .add("padding/", new byte[200_000])
                .fixtureClass("", Fixtures.SHAPE)
                .build());
        AnalysisResult result = Fixtures.analyze(jar,
                AnalysisOptions.defaults().withLimits(AnalysisLimits.defaults().withMaxTotalBytes(50_000)));

        assertTrue(result.partial());
        assertTrue(Fixtures.hasDiagnostic(result, "LIMIT_TOTAL_BYTES"));
        assertTrue(result.classes().isEmpty());
    }

    @Test
    void contentOfADirectoryEntryInsideALibraryCountsAgainstTheByteLimit() {
        byte[] library = new JarBuilder().add("padding/", new byte[200_000]).build();
        Path jar = Fixtures.write(temp, "boot.jar", new JarBuilder().manifest()
                .add("BOOT-INF/lib/padded-1.0.jar", library)
                .build());
        AnalysisResult result = Fixtures.analyze(jar,
                AnalysisOptions.defaults().withLimits(AnalysisLimits.defaults().withMaxTotalBytes(50_000)));

        assertTrue(result.partial());
        assertTrue(Fixtures.hasDiagnostic(result, "LIMIT_TOTAL_BYTES"));
    }

    @Test
    void entryCountThatCannotBeVerifiedIsReported() {
        Path jar = Fixtures.write(temp, "zip64.jar", withUnknownEntryCount(
                new JarBuilder().manifest().fixtureClass("", Fixtures.SHAPE).build()));
        AnalysisResult result = Fixtures.analyze(jar);

        assertTrue(result.partial());
        List<Diagnostic> unverified = Fixtures.diagnostics(result, "ARCHIVE_ENTRY_COUNT_UNVERIFIED");
        assertEquals(1, unverified.size());
        assertNull(unverified.get(0).entry());
        assertEquals(List.of("fixtures.simple.Shape"), Fixtures.classNames(result));
    }

    @Test
    void entryCountOfALibraryThatCannotBeVerifiedIsReported() {
        byte[] library = withUnknownEntryCount(new JarBuilder().manifest().build());
        Path jar = Fixtures.write(temp, "boot.jar", new JarBuilder().manifest()
                .add("BOOT-INF/lib/zip64-1.0.jar", library)
                .build());
        AnalysisResult result = Fixtures.analyze(jar);

        assertTrue(result.partial());
        assertEquals(List.of("BOOT-INF/lib/zip64-1.0.jar"),
                Fixtures.diagnostics(result, "ARCHIVE_ENTRY_COUNT_UNVERIFIED").stream().map(Diagnostic::entry)
                        .toList());
        assertFalse(Fixtures.hasDiagnostic(result, "NESTED_ARCHIVE_INCONSISTENT"));
    }

    @Test
    void entryLimitAppliesToEachArchiveSeparately() {
        byte[] library = new JarBuilder().manifest().add("a.txt", "a").add("b.txt", "b").build();
        Path jar = Fixtures.write(temp, "boot.jar", new JarBuilder().manifest()
                .add("BOOT-INF/lib/one-1.0.jar", library)
                .add("BOOT-INF/lib/two-1.0.jar", library)
                .build());
        AnalysisResult result = Fixtures.analyze(jar,
                AnalysisOptions.defaults().withLimits(AnalysisLimits.defaults().withMaxEntries(3)));

        assertFalse(Fixtures.hasDiagnostic(result, "LIMIT_ENTRIES"));
        assertFalse(result.partial());
    }

    @Test
    void libraryOverTheEntryLimitIsCutWithoutStoppingTheOuterArchive() {
        byte[] library = new JarBuilder().manifest().add("a.txt", "a").add("b.txt", "b").add("c.txt", "c").build();
        Path jar = Fixtures.write(temp, "boot.jar", new JarBuilder().manifest()
                .add("BOOT-INF/lib/crowded-1.0.jar", library)
                .fixtureClass("BOOT-INF/classes/", Fixtures.SHAPE)
                .build());
        AnalysisResult result = Fixtures.analyze(jar,
                AnalysisOptions.defaults().withLimits(AnalysisLimits.defaults().withMaxEntries(3)));

        assertTrue(result.partial());
        assertEquals(List.of("BOOT-INF/lib/crowded-1.0.jar"),
                Fixtures.diagnostics(result, "LIMIT_ENTRIES").stream().map(Diagnostic::entry).toList());
        assertFalse(Fixtures.hasDiagnostic(result, "NESTED_ARCHIVE_INCONSISTENT"));
        assertEquals(List.of("fixtures.simple.Shape"), Fixtures.classNames(result));
    }

    /** Overwrites the entry count of the end record with 0xFFFF, the value that defers to a ZIP64 record. */
    private static byte[] withUnknownEntryCount(byte[] archive) {
        byte[] patched = archive.clone();
        int endRecord = patched.length - 22;
        assertEquals('P', patched[endRecord]);
        for (int offset = 8; offset < 12; offset++) {
            patched[endRecord + offset] = (byte) 0xFF;
        }
        return patched;
    }
}
