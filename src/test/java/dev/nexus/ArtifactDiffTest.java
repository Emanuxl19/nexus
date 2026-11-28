package dev.nexus;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.nexus.analysis.ArtifactComparator;
import dev.nexus.analysis.FindingFactory;
import dev.nexus.cli.NexusCli;
import dev.nexus.domain.AnalysisOptions;
import dev.nexus.domain.AnalysisResult;
import dev.nexus.domain.ArtifactDiff;
import dev.nexus.domain.ArtifactInfo;
import dev.nexus.domain.ArtifactLayout;
import dev.nexus.domain.ClassInfo;
import dev.nexus.domain.ClassOrigin;
import dev.nexus.domain.Dependency;
import dev.nexus.domain.Evidence;
import dev.nexus.domain.EvidenceStatus;
import dev.nexus.domain.FieldInfo;
import dev.nexus.domain.Finding;
import dev.nexus.domain.MethodInfo;
import dev.nexus.export.DiffExporter;
import dev.nexus.testing.Fixtures;
import dev.nexus.testing.JarBuilder;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Comparison of two artifacts. The comparator runs on hand-built results and its output is checked, byte for byte,
 * against reviewed files under src/test/resources/dev/nexus/golden; regenerate them with -Dnexus.golden.update=true
 * after an intended change and read the diff. The command is then run on real fixture archives.
 */
class ArtifactDiffTest {

    private static final String RESOURCE_DIR = "dev/nexus/golden/";

    private record Run(int code, String out, String err) {
    }

    @TempDir
    Path temp;

    @Test
    void jsonComparisonMatchesTheReviewedFile() throws IOException {
        assertMatchesGolden("diff.json", new DiffExporter().json(diff()));
    }

    @Test
    void markdownComparisonMatchesTheReviewedFile() throws IOException {
        assertMatchesGolden("diff.md", new DiffExporter().markdown(diff()));
    }

    @Test
    void classesAreSortedIntoAddedRemovedChangedUnchangedAndAmbiguous() {
        ArtifactDiff diff = diff();

        assertEquals(List.of("app.New"), diff.addedClasses());
        assertEquals(List.of("app.Gone"), diff.removedClasses());
        assertEquals(List.of("app.Changed"), diff.changedClasses().stream().map(c -> c.name()).toList());
        assertEquals(List.of("app.Twice"), diff.ambiguousClasses());
        assertEquals(1, diff.unchangedClasses());
        assertFalse(diff.identical());
        assertTrue(diff.oldPartial());
        assertFalse(diff.newPartial());
    }

    @Test
    void aResultComparedWithItselfIsIdentical() {
        AnalysisResult result = oldResult();
        ArtifactDiff diff = new ArtifactComparator().compare(result, result);

        assertTrue(diff.identical());
        assertEquals(3, diff.unchangedClasses());
        assertEquals(List.of("app.Twice"), diff.ambiguousClasses());
        String markdown = new String(new DiffExporter().markdown(diff), StandardCharsets.UTF_8);
        assertTrue(markdown.contains("The two analyses reported no difference."), markdown);
        assertTrue(markdown.contains("At least one analysis was partial"), markdown);
    }

    @Test
    void eachKindOfDifferenceAloneIsEnoughToMakeTheArtifactsDiffer() {
        AnalysisResult base = result("a.jar", List.of(type("app.A", 61, List.of(), null, List.of(), List.of(),
                List.of())), List.of(), List.of(), false);
        AnalysisResult otherClass = result("a.jar", List.of(type("app.B", 61, List.of(), null, List.of(), List.of(),
                List.of())), List.of(), List.of(), false);
        AnalysisResult withEndpoint = result("a.jar", base.classes(), List.of(endpoint("GET", "/x", "app.A#x()V")),
                List.of(), false);
        AnalysisResult withDependency = result("a.jar", base.classes(), List.of(),
                List.of(library("g", "core", "1.0", "aa")), false);
        ArtifactComparator comparator = new ArtifactComparator();

        assertTrue(comparator.compare(base, base).identical());
        assertFalse(comparator.compare(base, otherClass).identical());
        assertFalse(comparator.compare(otherClass, base).identical());
        assertFalse(comparator.compare(base, withEndpoint).identical());
        assertFalse(comparator.compare(base, withDependency).identical());
        assertFalse(comparator.compare(base, result("a.jar", List.of(type("app.A", 65, List.of(), null, List.of(),
                List.of(), List.of())), List.of(), List.of(), false)).identical());
    }

    @Test
    void endpointChangesAreOrderedByPathThenMethodThenHandler() {
        AnalysisResult before = result("a.jar", List.of(), List.of(endpoint("GET", "/z", "app.C#z()V"),
                endpoint("POST", "/m", "app.C#m()V")), List.of(), false);
        AnalysisResult after = result("a.jar", List.of(), List.of(endpoint("GET", "/a", "app.C#a()V"),
                endpoint("GET", "/m", "app.C#m()V"), endpoint("GET", "/m", "app.B#m()V")), List.of(), false);

        assertEquals(List.of("ADDED GET /a app.C#a()V", "ADDED GET /m app.B#m()V", "ADDED GET /m app.C#m()V",
                "REMOVED POST /m app.C#m()V", "REMOVED GET /z app.C#z()V"),
                new ArtifactComparator().compare(before, after).endpointChanges().stream()
                        .map(e -> e.change() + " " + e.httpMethod() + " " + e.path() + " " + e.handler()).toList());
    }

    @Test
    void markdownWarnsWhenEitherAnalysisWasPartialAndOnlyThen() {
        AnalysisResult complete = result("a.jar", List.of(), List.of(), List.of(), false);
        AnalysisResult partial = result("a.jar", List.of(), List.of(), List.of(), true);
        String warning = "At least one analysis was partial";

        assertFalse(markdown(complete, complete).contains(warning));
        assertTrue(markdown(partial, complete).contains(warning));
        assertTrue(markdown(complete, partial).contains(warning));
        assertTrue(markdown(complete, partial).contains("| New | a.jar | " + "cd".repeat(32)
                + " | 1000 | PLAIN_JAR | partial |"));
    }

    @Test
    void markdownShowsAtMostFiveHundredRowsPerSectionAndSaysWhenItCuts() {
        String note = "Showing the first 500 of 501 rows. The JSON comparison is complete.";

        String atLimit = markdown(result("a.jar", List.of(), List.of(), List.of(), false),
                result("a.jar", many(500), List.of(), List.of(), false));
        assertEquals(500, atLimit.lines().filter(line -> line.startsWith("- app.C")).count());
        assertFalse(atLimit.contains("Showing the first"), "no cut at exactly 500");

        String above = markdown(result("a.jar", List.of(), List.of(), List.of(), false),
                result("a.jar", many(501), List.of(), List.of(), false));
        assertEquals(500, above.lines().filter(line -> line.startsWith("- app.C")).count());
        assertTrue(above.contains(note), above.substring(above.length() - 900));

        String members = markdown(result("a.jar", List.of(holder(0)), List.of(), List.of(), false),
                result("a.jar", List.of(holder(501)), List.of(), List.of(), false));
        assertEquals(500, members.lines().filter(line -> line.startsWith("| app.Holder | ADDED")).count());
        assertTrue(members.contains(note));
        String membersAtLimit = markdown(result("a.jar", List.of(holder(0)), List.of(), List.of(), false),
                result("a.jar", List.of(holder(500)), List.of(), List.of(), false));
        assertEquals(500, membersAtLimit.lines().filter(line -> line.startsWith("| app.Holder | ADDED")).count());
        assertFalse(membersAtLimit.contains("Showing the first"));
    }

    @Test
    void commandRefusesAnExistingOutputBeforeReadingAnyInput() throws IOException {
        Path existing = temp.resolve("existing.md");
        Files.writeString(existing, "keep");

        Run run = run("diff", temp.resolve("no-old.jar").toString(), temp.resolve("no-new.jar").toString(), "--out",
                existing.toString());

        assertEquals(2, run.code(), run.err());
        assertEquals("keep", Files.readString(existing));
    }

    @Test
    void commandWritesTheComparisonAndSummarisesIt() throws IOException {
        Path oldJar = Fixtures.write(temp, "old.jar", Fixtures.simpleJar().build());
        Path newJar = Fixtures.write(temp, "new.jar", Fixtures.simpleJar().fixtureClass("", Fixtures.CALL_KINDS)
                .build());
        Path out = temp.resolve("diff.md");

        Run run = run("diff", oldJar.toString(), newJar.toString(), "--out", out.toString());

        assertEquals(0, run.code(), run.err());
        assertTrue(run.out().contains(out.toString()), run.out());
        assertTrue(run.err().contains("nexus: comparison: 1 classes added, 0 removed, 0 changed, 0 endpoint"
                + " changes, 0 dependency changes"), run.err());
        String markdown = Files.readString(out, StandardCharsets.UTF_8);
        assertTrue(markdown.startsWith("# NEXUS comparison: old.jar -> new.jar"), markdown);
        assertTrue(markdown.contains("- fixtures.calls.CallKinds"), markdown);

        Run refused = run("diff", oldJar.toString(), newJar.toString(), "--out", out.toString());
        assertEquals(2, refused.code());
        Path json = temp.resolve("diff.json");
        assertEquals(0, run("diff", oldJar.toString(), oldJar.toString(), "--out", json.toString(), "--format",
                "json").code());
        assertTrue(Files.readString(json, StandardCharsets.UTF_8).contains("\"identical\" : true"));
    }

    @Test
    void commandReturnsThePartialCodeWhenEitherSideIsPartialAndRejectsAMissingFile() {
        Path complete = Fixtures.write(temp, "ok.jar", Fixtures.simpleJar().build());
        Path partial = Fixtures.write(temp, "partial.jar", new JarBuilder().manifest()
                .fixtureClass("", Fixtures.SHAPE).add("../escape.bin", "x").build());

        assertEquals(3, run("diff", partial.toString(), complete.toString(), "--out",
                temp.resolve("a.md").toString()).code());
        assertEquals(3, run("diff", complete.toString(), partial.toString(), "--out",
                temp.resolve("b.md").toString()).code());
        assertEquals(4, run("diff", complete.toString(), temp.resolve("missing.jar").toString(), "--out",
                temp.resolve("c.md").toString()).code());
        assertEquals(2, run("diff", complete.toString(), "--out", temp.resolve("d.md").toString()).code());
    }

    private static String markdown(AnalysisResult before, AnalysisResult after) {
        return new String(new DiffExporter().markdown(new ArtifactComparator().compare(before, after)),
                StandardCharsets.UTF_8);
    }

    private static List<ClassInfo> many(int count) {
        List<ClassInfo> classes = new ArrayList<>();
        for (int index = 0; index < count; index++) {
            classes.add(plain(String.format("app.C%04d", index)));
        }
        return classes;
    }

    /** A class with the given number of methods, so that comparing two of them yields that many member rows. */
    private static ClassInfo holder(int methods) {
        List<MethodInfo> declared = new ArrayList<>();
        for (int index = 0; index < methods; index++) {
            declared.add(method("m" + index, "()V", 1));
        }
        return type("app.Holder", 61, List.of(), null, List.of(), List.of(), declared);
    }

    private static ArtifactDiff diff() {
        return new ArtifactComparator().compare(oldResult(), newResult());
    }

    private static AnalysisResult oldResult() {
        ClassInfo changed = type("app.Changed", 61, List.of("public"), "app.Base", List.of("a.I", "a.Old"),
                List.of(field("count", "I", "private"), field("gone", "J")),
                List.of(method("run", "()V", 5, "public"), method("drop", "()V", 1), method("keep", "()V", 3)));
        return result("orders-1.0 <old>.jar", List.of(same(), plain("app.Gone"), changed, plain("app.Twice"),
                plain("app.Twice")),
                List.of(endpoint("GET", "/a", "app.C#a()V"), endpoint("GET", "/b|x", "app.C#b()V"), sql()),
                List.of(library("g", "core", "1.0", "aa"), library(null, null, null, "bb"),
                        library(null, "util", "2.0", "cc"), embedded("1.0")),
                true);
    }

    private static AnalysisResult newResult() {
        ClassInfo changed = type("app.Changed", 65, List.of("public", "final"), "app.Other", List.of("a.I", "a.New"),
                List.of(field("count", "I", "private", "final"), field("added", "Z")),
                List.of(method("run", "()V", 9, "public", "static"), method("keep", "()V", 3),
                        method("fresh", "(I)V", 2)));
        return result("orders-1.1.jar", List.of(same(), plain("app.New"), changed, plain("app.Twice")),
                List.of(endpoint("GET", "/a", "app.C#a()V"), endpoint("POST", "/b|x", "app.C#b()V")),
                List.of(library("g", "core", "1.1", "dd"), library(null, "util", "2.0", "ee"), embedded("1.0"),
                        new Dependency(Dependency.MANIFEST_CLASS_PATH, "extra.jar", "META-INF/MANIFEST.MF", null,
                                null, null, EvidenceStatus.UNKNOWN, "FILE_NAME", null, null, false)),
                false);
    }

    private static ClassInfo same() {
        return type("app.Same", 61, List.of("public"), "java.lang.Object", List.of("a.I"),
                List.of(field("id", "J", "private")), List.of(method("id", "()J", 2, "public")));
    }

    private static ClassInfo plain(String name) {
        return type(name, 61, List.of("public"), "java.lang.Object", List.of(), List.of(), List.of());
    }

    private static ClassInfo type(String name, int major, List<String> modifiers, String superName,
            List<String> interfaces, List<FieldInfo> fields, List<MethodInfo> methods) {
        return new ClassInfo(name.replace('.', '/') + ".class", ClassOrigin.APPLICATION, null, name, major, 0, 1,
                modifiers, superName, interfaces, null, null, List.of(), fields, methods, List.of());
    }

    private static FieldInfo field(String name, String descriptor, String... modifiers) {
        return new FieldInfo(name, descriptor, null, 0, List.of(modifiers), List.of());
    }

    private static MethodInfo method(String name, String descriptor, int instructions, String... modifiers) {
        return new MethodInfo(name, descriptor, null, 0, List.of(modifiers), List.of(), List.of(), true,
                instructions, null);
    }

    private static Finding endpoint(String httpMethod, String path, String handler) {
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("httpMethod", httpMethod);
        value.put("path", path);
        return new FindingFactory("ab".repeat(32)).create(Finding.DECLARED_ENDPOINT, EvidenceStatus.OBSERVED, handler,
                value, new Evidence("app/C.class", "app.C", null, null, null, null, Evidence.CLASSFILE_ANNOTATION),
                List.of());
    }

    private static Finding sql() {
        return new FindingFactory("ab".repeat(32)).create(Finding.SQL_STRING, EvidenceStatus.OBSERVED, "app.C#q()V",
                Map.of("httpMethod", "GET", "path", "/not-an-endpoint"),
                new Evidence("app/C.class", "app.C", null, null, null, null, Evidence.CLASSFILE_CONSTANT), List.of());
    }

    private static Dependency library(String groupId, String artifactId, String version, String shaSeed) {
        String name = artifactId == null ? "plain.jar" : artifactId + "-" + version + ".jar";
        return new Dependency(Dependency.NESTED_LIBRARY, name, "BOOT-INF/lib/" + name, groupId, artifactId, version,
                artifactId == null ? EvidenceStatus.UNKNOWN : EvidenceStatus.INFERRED, "FILE_NAME",
                shaSeed.repeat(32), 10L, false);
    }

    private static Dependency embedded(String version) {
        return new Dependency(Dependency.EMBEDDED_COORDINATES, "app", "META-INF/maven/g/app/pom.properties", "g",
                "app", version, EvidenceStatus.OBSERVED, "POM_PROPERTIES", null, null, false);
    }

    private static AnalysisResult result(String fileName, List<ClassInfo> classes, List<Finding> findings,
            List<Dependency> dependencies, boolean partial) {
        ArtifactInfo artifact = new ArtifactInfo(fileName, "cd".repeat(32), 1_000L, ArtifactLayout.PLAIN_JAR,
                new TreeMap<>(), false);
        return new AnalysisResult(AnalysisResult.SCHEMA_VERSION, artifact, AnalysisOptions.defaults(), classes,
                List.of(), dependencies, List.of(), findings, List.of(), List.of(), partial);
    }

    private static void assertMatchesGolden(String name, byte[] actual) throws IOException {
        String text = new String(actual, StandardCharsets.UTF_8);
        if (Boolean.getBoolean("nexus.golden.update")) {
            Path target = Path.of("src", "test", "resources").resolve(RESOURCE_DIR).resolve(name);
            Files.createDirectories(target.getParent());
            Files.writeString(target, text, StandardCharsets.UTF_8);
            return;
        }
        try (InputStream in = ArtifactDiffTest.class.getResourceAsStream("/" + RESOURCE_DIR + name)) {
            assertNotNull(in, "golden file missing: " + name);
            assertEquals(new String(in.readAllBytes(), StandardCharsets.UTF_8), text, name);
        }
    }

    private static Run run(String... args) {
        StringWriter out = new StringWriter();
        StringWriter err = new StringWriter();
        int code = NexusCli.run(args, new PrintWriter(out), new PrintWriter(err));
        return new Run(code, out.toString(), err.toString());
    }
}
