package dev.nexus;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.nexus.cli.NexusCli;
import dev.nexus.testing.Fixtures;
import dev.nexus.testing.JarBuilder;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CliTest {

    private record Run(int code, String out, String err) {
    }

    @TempDir
    Path temp;

    @Test
    void t16_helpAndVersionSucceed() {
        Run help = run("--help");
        assertEquals(0, help.code());
        assertTrue(help.out().contains("analyze"));
        assertTrue(help.out().contains("inspect"));
        assertTrue(help.out().contains("Exit codes"));
        assertTrue(help.err().isEmpty());

        Run version = run("--version");
        assertEquals(0, version.code());
        assertTrue(version.out().trim().matches("nexus \\d+\\.\\d+\\.\\d+.*"), version.out());

        assertEquals(0, run("analyze", "--help").code());
    }

    @Test
    void t16_invalidUsageExitsWithTwo() {
        Path jar = simpleJar();
        assertEquals(2, run().code());
        assertEquals(2, run("--no-such-option").code());
        assertEquals(2, run("analyze", jar.toString()).code());
        assertEquals(2, run("analyze", jar.toString(), "--out", temp.resolve("o1").toString(), "--format", "xml")
                .code());
        assertEquals(2, run("inspect", jar.toString()).code());
        assertEquals(2, run("inspect", jar.toString(), "--classes", "--calls").code());
        assertEquals(2, run("inspect", jar.toString(), "--classes", "--target-java", "5").code());
        assertEquals(2, run("inspect", jar.toString(), "--classes", "--max-entries", "0").code());
        assertEquals(2, run("graph", jar.toString(), "--format", "dot", "--out", temp.resolve("g").toString())
                .code());
        assertFalse(Files.exists(temp.resolve("o1")));
    }

    @Test
    void t16_rejectedInputExitsWithFour() {
        Run missing = run("inspect", temp.resolve("missing.jar").toString(), "--classes");
        assertEquals(4, missing.code());
        assertTrue(missing.err().contains("input rejected"));
        assertTrue(missing.out().isEmpty());

        Path text = Fixtures.write(temp, "text.jar", "hello".getBytes(StandardCharsets.UTF_8));
        assertEquals(4, run("analyze", text.toString(), "--out", temp.resolve("o2").toString()).code());
        assertFalse(Files.exists(temp.resolve("o2")));
        assertEquals(4, run("inspect", simpleJar().toString(), "--classes", "--max-input-bytes", "10").code());
    }

    @Test
    void t16_analyzeWritesReportsAndProtectsExistingFiles() throws IOException {
        Path jar = simpleJar();
        Path out = temp.resolve("reports");

        Run first = run("analyze", jar.toString(), "--out", out.toString());
        assertEquals(0, first.code(), first.err());
        Path json = out.resolve("nexus-report.json");
        assertTrue(Files.isRegularFile(json));
        assertTrue(Files.isRegularFile(out.resolve("nexus-report.md")));
        assertTrue(Files.isRegularFile(out.resolve("nexus-callgraph.graphml")));
        assertEquals(3, first.out().lines().count());
        assertTrue(first.err().contains("complete"));
        JsonNode tree = new ObjectMapper().readTree(json.toFile());
        assertEquals(3, tree.get("summary").get("classes").asInt());
        assertFalse(tree.get("partial").asBoolean());

        Files.writeString(json, "keep me");
        Run second = run("analyze", jar.toString(), "--out", out.toString());
        assertEquals(2, second.code());
        assertTrue(second.err().contains("already exists"));
        assertEquals("keep me", Files.readString(json));

        Run third = run("analyze", jar.toString(), "--out", out.toString(), "--overwrite");
        assertEquals(0, third.code(), third.err());
        assertEquals(3, new ObjectMapper().readTree(json.toFile()).get("summary").get("classes").asInt());
        try (var files = Files.list(out)) {
            assertEquals(3, files.count(), "no temporary file may be left behind");
        }

        Path jsonOnly = temp.resolve("json-only");
        assertEquals(0, run("analyze", jar.toString(), "--out", jsonOnly.toString(), "--format", "json").code());
        try (var files = Files.list(jsonOnly)) {
            assertEquals(List.of("nexus-report.json"), files.map(p -> p.getFileName().toString()).toList());
        }
    }

    @Test
    void t16_partialResultExitsWithThreeAndStillWritesReports() throws IOException {
        Path jar = Fixtures.write(temp, "corrupt.jar", new JarBuilder()
                .manifest()
                .fixtureClass("", Fixtures.SHAPE)
                .add("x/Broken.class", "garbage")
                .build());
        Path out = temp.resolve("partial");

        Run run = run("analyze", jar.toString(), "--out", out.toString());
        assertEquals(3, run.code());
        assertTrue(run.err().contains("CLASS_PARSE_FAILED"));
        assertTrue(run.err().contains("partial result"));
        assertTrue(new ObjectMapper().readTree(out.resolve("nexus-report.json").toFile()).get("partial")
                .asBoolean());
        assertTrue(Files.readString(out.resolve("nexus-report.md")).contains("This result is partial"));
    }

    @Test
    void t16_inspectPrintsResultsToStdoutAndDiagnosticsToStderr() {
        Path jar = Fixtures.write(temp, "boot.jar", Fixtures.bootJar().build());

        Run classes = run("inspect", jar.toString(), "--classes");
        assertEquals(0, classes.code(), classes.err());
        assertTrue(classes.out().contains(
                "fixtures.web.OrderController\tAPPLICATION\tBOOT-INF/classes/fixtures/web/OrderController.class"));
        assertFalse(classes.out().contains("nexus:"));
        assertTrue(classes.err().contains("nexus: complete"));

        Run endpoints = run("inspect", jar.toString(), "--endpoints");
        assertTrue(endpoints.out().lines().anyMatch(l -> l.startsWith("GET\t/orders/{id}\t")));
        assertTrue(endpoints.err().contains("MAPPING_ALIAS_CONFLICT"));

        Run dependencies = run("inspect", jar.toString(), "--dependencies");
        assertTrue(dependencies.out().contains("NESTED_LIBRARY\tcom.acme:acme-core:1.4.2\tOBSERVED"));
        assertTrue(dependencies.out().contains("unknown:unknown:unknown\tUNKNOWN\tlegacy.jar"));

        Run calls = run("inspect", jar.toString(), "--calls");
        assertTrue(calls.out().lines().anyMatch(l -> l.startsWith("DYNAMIC_SITE\tNOT_APPLICABLE\t")));
        assertTrue(calls.out().lines().anyMatch(l -> l.startsWith("INTERFACE_REFERENCE\tEXTERNAL\t")));

        Run withLibs = run("inspect", jar.toString(), "--classes", "--include-libs");
        assertTrue(withLibs.out().contains("com.acme.core.Engine\tLIBRARY"));
    }

    @Test
    void t16_graphAndReportWriteSingleFiles() throws IOException {
        Path jar = simpleJar();
        Path graph = temp.resolve("out/graph.graphml");
        assertEquals(0, run("graph", jar.toString(), "--format", "graphml", "--out", graph.toString()).code());
        assertTrue(Files.readString(graph).contains("<graphml"));
        assertEquals(2, run("graph", jar.toString(), "--out", graph.toString()).code());

        Path markdown = temp.resolve("out/report.md");
        assertEquals(0, run("report", jar.toString(), "--format", "markdown", "--out", markdown.toString()).code());
        assertTrue(Files.readString(markdown).startsWith("# NEXUS report: simple.jar"));

        Path json = temp.resolve("out/report.json");
        assertEquals(0, run("report", jar.toString(), "--format", "json", "--out", json.toString()).code());
        assertEquals("1.1", new ObjectMapper().readTree(json.toFile()).get("schemaVersion").asText());
    }

    @Test
    void t16_symbolicLinkAtOutputIsRefusedEvenWithOverwrite() throws IOException {
        Path victim = Files.writeString(temp.resolve("victim.txt"), "untouched");
        Path link = temp.resolve("link.md");
        boolean created;
        try {
            Files.createSymbolicLink(link, victim);
            created = true;
        } catch (IOException | UnsupportedOperationException e) {
            created = false;
        }
        assumeTrue(created, "symbolic links cannot be created in this environment");

        Run run = run("report", simpleJar().toString(), "--out", link.toString(), "--overwrite");
        assertEquals(2, run.code());
        assertEquals("untouched", Files.readString(victim));
    }

    @Test
    void t16_directoryAtOutputFileIsRefused() throws IOException {
        Path directory = Files.createDirectories(temp.resolve("taken"));
        Run run = run("report", simpleJar().toString(), "--out", directory.toString(), "--overwrite");
        assertEquals(2, run.code());
        assertTrue(Files.isDirectory(directory));
    }

    @Test
    void t16_reportBytesMatchBetweenCommands() throws IOException {
        Path jar = simpleJar();
        Path viaAnalyze = temp.resolve("a");
        Path viaReport = temp.resolve("b/report.json");
        assertEquals(0, run("analyze", jar.toString(), "--out", viaAnalyze.toString(), "--format", "json").code());
        assertEquals(0, run("report", jar.toString(), "--format", "json", "--out", viaReport.toString()).code());
        assertArrayEquals(Files.readAllBytes(viaAnalyze.resolve("nexus-report.json")),
                Files.readAllBytes(viaReport));
    }

    private Path simpleJar() {
        return Fixtures.write(temp.resolve("input"), "simple.jar", Fixtures.simpleJar().build());
    }

    private static Run run(String... args) {
        StringWriter out = new StringWriter();
        StringWriter err = new StringWriter();
        int code = NexusCli.run(args, new PrintWriter(out), new PrintWriter(err));
        return new Run(code, out.toString(), err.toString());
    }
}
