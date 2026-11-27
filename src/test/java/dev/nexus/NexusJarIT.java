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
import java.util.ArrayList;
import java.util.List;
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
        assertEquals("nexus 0.1.0", version.out().trim());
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
