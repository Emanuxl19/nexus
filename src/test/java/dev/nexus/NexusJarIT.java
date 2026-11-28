package dev.nexus;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.nexus.testing.Fixtures;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Runs the packaged NEXUS JAR as a subprocess. Only NEXUS is executed; the fixture artifacts are passed as files.
 * The fixture JARs are also left under target/fixtures so the same commands can be repeated by hand.
 */
class NexusJarIT {

    private record Run(int code, String out, String err) {
    }

    private static Path nexusJar;
    private static Path bootFixture;
    private static Path simpleFixture;

    @TempDir
    Path temp;

    @BeforeAll
    static void locateArtifacts() {
        nexusJar = Path.of(System.getProperty("nexus.jar"));
        assertTrue(Files.isRegularFile(nexusJar), "packaged jar not found: " + nexusJar);
        Path fixtures = Path.of(System.getProperty("nexus.fixtures.dir"));
        bootFixture = Fixtures.write(fixtures, "demo-boot-app.jar", Fixtures.bootJar().build());
        simpleFixture = Fixtures.write(fixtures, "simple-shapes.jar", Fixtures.simpleJar().build());
    }

    @Test
    void packagedJarReportsHelpAndVersion() throws Exception {
        Run help = run("--help");
        assertEquals(0, help.code(), help.err());
        assertTrue(help.out().contains("Usage: nexus"));

        Run version = run("--version");
        assertEquals(0, version.code());
        assertEquals("nexus " + dev.nexus.infrastructure.ToolInfo.version(), version.out().trim());
        assertTrue(dev.nexus.infrastructure.ToolInfo.version().matches("[0-9]+\\.[0-9]+\\.[0-9]+"),
                "the version was not filled in by the build");
    }

    @Test
    void packagedJarAnalyzesBootFixtureIntoThreeReports() throws Exception {
        Path out = temp.resolve("reports");
        Run run = run("analyze", bootFixture.toString(), "--out", out.toString(), "--include-libs");
        assertEquals(0, run.code(), run.err());

        JsonNode json = new ObjectMapper().readTree(out.resolve("nexus-report.json").toFile());
        assertEquals("1.1", json.get("schemaVersion").asText());
        assertEquals("SPRING_BOOT_JAR", json.get("artifact").get("layout").asText());
        assertEquals("demo-boot-app.jar", json.get("artifact").get("fileName").asText());
        assertFalse(json.get("partial").asBoolean());
        assertTrue(json.get("summary").get("classes").asInt() >= 16);
        assertTrue(json.get("findings").size() > 10);
        assertTrue(Files.readString(out.resolve("nexus-report.md")).contains("## Declared endpoints"));
        assertTrue(Files.readString(out.resolve("nexus-callgraph.graphml")).contains("edgedefault=\"directed\""));

        Run again = run("analyze", bootFixture.toString(), "--out", out.toString());
        assertEquals(2, again.code());
    }

    @Test
    void packagedJarUsesDocumentedExitCodes() throws Exception {
        assertEquals(2, run("inspect", simpleFixture.toString()).code());
        assertEquals(4, run("inspect", temp.resolve("absent.jar").toString(), "--classes").code());

        Run limited = run("inspect", simpleFixture.toString(), "--classes", "--max-entries", "2");
        assertEquals(3, limited.code());
        assertTrue(limited.err().contains("LIMIT_ENTRIES"));
        assertEquals("fixtures.simple.Shape\tAPPLICATION\tfixtures/simple/Shape.class", limited.out().trim());
    }

    @Test
    void packagedJarWritesUtf8ToStandardOutput() throws Exception {
        Path jar = Fixtures.write(temp, "weird.jar", new dev.nexus.testing.JarBuilder()
                .manifest()
                .add("weird/W.class", Fixtures.weirdClass())
                .build());
        Run run = run("inspect", jar.toString(), "--classes");
        assertEquals(0, run.code(), run.err());
        assertTrue(run.out().contains("Çlass"), run.out());
    }

    /**
     * Analyses the NEXUS JAR itself, which bundles three libraries with deep hierarchies, and checks every inherited
     * target again from the class inventory of the report: the declaring class must be a supertype of the owner,
     * must declare the method, and the owner must not.
     */
    @Test
    void inheritedTargetsOfTheSelfAnalysisAgreeWithTheReportedHierarchy() throws Exception {
        Path out = temp.resolve("self");
        Run run = run("analyze", nexusJar.toString(), "--out", out.toString());
        assertEquals(0, run.code(), run.err());
        JsonNode json = new ObjectMapper().readTree(out.resolve("nexus-report.json").toFile());

        Map<String, JsonNode> classes = new HashMap<>();
        Map<String, Set<String>> methods = new HashMap<>();
        for (JsonNode info : json.get("classes")) {
            String name = info.get("name").asText();
            classes.put(name, info);
            Set<String> declared = new HashSet<>();
            info.get("methods").forEach(m -> declared.add(m.get("name").asText() + m.get("descriptor").asText()));
            methods.put(name, declared);
        }

        int inherited = 0;
        for (JsonNode call : json.get("callReferences")) {
            if (!call.get("resolution").asText().equals("DECLARED_ON_SUPERTYPE")) {
                continue;
            }
            inherited++;
            JsonNode target = call.get("target");
            String owner = target.get("owner").asText();
            String declaring = target.get("declaringClass").asText();
            String key = target.get("name").asText() + target.get("descriptor").asText();
            assertTrue(supertypes(owner, classes).contains(declaring), declaring + " is not above " + owner);
            assertTrue(methods.get(declaring).contains(key), declaring + " does not declare " + key);
            assertFalse(methods.get(owner).contains(key), owner + " declares " + key + " itself");
            assertEquals(classes.get(declaring).get("entry").asText(), target.get("entry").asText());
        }
        assertTrue(inherited > 1000, "only " + inherited + " inherited targets; the check would prove little");
    }

    private static Set<String> supertypes(String name, Map<String, JsonNode> classes) {
        Set<String> seen = new HashSet<>();
        Deque<String> pending = new ArrayDeque<>(List.of(name));
        while (!pending.isEmpty()) {
            JsonNode info = classes.get(pending.pop());
            if (info == null) {
                continue;
            }
            List<String> parents = new ArrayList<>();
            if (!info.get("superName").isNull()) {
                parents.add(info.get("superName").asText());
            }
            info.get("interfaces").forEach(parent -> parents.add(parent.asText()));
            for (String parent : parents) {
                if (seen.add(parent)) {
                    pending.push(parent);
                }
            }
        }
        return seen;
    }

    private Run run(String... args) throws IOException, InterruptedException {
        List<String> command = new ArrayList<>();
        command.add(Path.of(System.getProperty("java.home"), "bin", "java").toString());
        command.add("-jar");
        command.add(nexusJar.toString());
        command.addAll(List.of(args));
        Path stdout = Files.createTempFile(temp, "stdout", ".txt");
        Path stderr = Files.createTempFile(temp, "stderr", ".txt");
        Process process = new ProcessBuilder(command)
                .redirectOutput(stdout.toFile())
                .redirectError(stderr.toFile())
                .start();
        assertTrue(process.waitFor(120, TimeUnit.SECONDS), "nexus did not finish");
        return new Run(process.exitValue(), Files.readString(stdout, StandardCharsets.UTF_8),
                Files.readString(stderr, StandardCharsets.UTF_8));
    }
}
