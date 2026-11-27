package dev.nexus;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.nexus.cli.NexusCli;
import dev.nexus.domain.AnalysisLimits;
import dev.nexus.domain.AnalysisOptions;
import dev.nexus.domain.AnalysisResult;
import dev.nexus.domain.Diagnostic;
import dev.nexus.infrastructure.DiagnosticLog;
import dev.nexus.testing.Fixtures;
import dev.nexus.testing.JarBuilder;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Validation of limits, the diagnostic log and what the commands print and return. */
class LimitsAndCliUnitsTest {

    private record Run(int code, String out, String err) {
    }

    @TempDir
    Path temp;

    @Test
    void everyLimitRejectsZeroAndNamesItself() {
        AnalysisLimits defaults = AnalysisLimits.defaults();

        assertRejected("maxInputBytes must be positive", () -> defaults.withMaxInputBytes(0));
        assertRejected("maxEntries must be positive", () -> defaults.withMaxEntries(0));
        assertRejected("maxEntryBytes must be positive", () -> defaults.withMaxEntryBytes(0));
        assertRejected("maxNestedJarBytes must be positive", () -> defaults.withMaxNestedJarBytes(0));
        assertRejected("maxTotalBytes must be positive", () -> defaults.withMaxTotalBytes(0));
        assertRejected("maxFindings must be positive", () -> defaults.withMaxFindings(0));
        assertRejected("maxCallEdges must be positive", () -> defaults.withMaxCallEdges(0));
        assertRejected("maxDiagnostics must be positive", () -> defaults.withMaxDiagnostics(0));
        assertRejected("maxNestedDepth must be 0 or 1", () -> defaults.withMaxNestedDepth(-1));
        assertRejected("maxNestedDepth must be 0 or 1", () -> defaults.withMaxNestedDepth(2));
        assertRejected("timeBudgetMillis must not be negative", () -> defaults.withTimeBudgetMillis(-1));

        assertEquals(1, defaults.withMaxEntries(1).maxEntries());
        assertEquals(0, defaults.withMaxNestedDepth(0).maxNestedDepth());
        assertEquals(0, defaults.withTimeBudgetMillis(0).timeBudgetMillis());
    }

    @Test
    void targetJavaIsAcceptedFromEightToNinetyNine() {
        AnalysisOptions defaults = AnalysisOptions.defaults();

        assertEquals(8, defaults.withTargetJava(8).targetJava());
        assertEquals(99, defaults.withTargetJava(99).targetJava());
        assertRejected("targetJava must be between 8 and 99", () -> defaults.withTargetJava(7));
        assertRejected("targetJava must be between 8 and 99", () -> defaults.withTargetJava(100));
        assertRejected("limits are required", () -> defaults.withLimits(null));
    }

    @Test
    void diagnosticLogSortsKeepsUpToItsLimitAndReportsWhatItDropped() {
        DiagnosticLog exact = new DiagnosticLog(3);
        exact.warning("B", "second", "z.class");
        exact.info("B", "first", null);
        exact.info("A", "zeta", "e");
        exact.info("A", "alpha", "e");

        assertTrue(exact.hasErrors());
        assertEquals(List.of("A e zeta", "B null first", "B z.class second", "DIAGNOSTICS_TRUNCATED null"
                + " 1 further diagnostics were not recorded (limit 3)"),
                exact.sorted().stream().map(d -> d.code() + " " + d.entry() + " " + d.message()).toList());

        DiagnosticLog full = new DiagnosticLog(2);
        full.info("B", "m", null);
        full.info("A", "m", null);
        assertFalse(full.hasErrors());
        assertEquals(List.of("A", "B"), full.sorted().stream().map(Diagnostic::code).toList());

        DiagnosticLog withError = new DiagnosticLog(2);
        withError.error("E", "m", null);
        assertTrue(withError.hasErrors());
    }

    @Test
    void findingsAreCutOnlyAboveTheLimitAndTheCutIsExplained() {
        Path jar = Fixtures.write(temp, "boot.jar", Fixtures.bootJar().build());
        int total = Fixtures.analyze(jar).findings().size();
        assertTrue(total > 2);

        AnalysisResult atLimit = Fixtures.analyze(jar, AnalysisOptions.defaults()
                .withLimits(AnalysisLimits.defaults().withMaxFindings(total)));
        assertEquals(total, atLimit.findings().size());
        assertFalse(Fixtures.hasDiagnostic(atLimit, "OUTPUT_TRUNCATED"));

        AnalysisResult cut = Fixtures.analyze(jar, AnalysisOptions.defaults()
                .withLimits(AnalysisLimits.defaults().withMaxFindings(total - 1)));
        assertEquals(total - 1, cut.findings().size());
        assertTrue(cut.partial());
        assertTrue(Fixtures.diagnostics(cut, "OUTPUT_TRUNCATED").stream()
                .anyMatch(d -> d.message().equals("findings were cut from " + total + " to " + (total - 1))));
    }

    @Test
    void timeBudgetOptionIsValidatedAtBothEnds() {
        String jar = simpleJar().toString();

        Run negative = run("inspect", jar, "--classes", "--time-budget-seconds", "-1");
        assertEquals(2, negative.code());
        assertTrue(negative.err().contains("time budget must be between 0 and 86400 seconds"), negative.err());
        assertEquals(2, run("inspect", jar, "--classes", "--time-budget-seconds", "86401").code());
        assertEquals(0, run("inspect", jar, "--classes", "--time-budget-seconds", "86400").code());

        Run zero = run("inspect", jar, "--classes", "--time-budget-seconds", "0");
        assertEquals(3, zero.code());
        assertTrue(zero.err().contains("TIME_BUDGET_EXCEEDED"), zero.err());
        assertTrue(zero.err().contains("nexus: partial result: 0 classes,"), zero.err());
    }

    @Test
    void summaryLineStatesCompletenessAndCounts() {
        Run run = run("inspect", simpleJar().toString(), "--classes");

        assertEquals(0, run.code());
        assertTrue(run.err().contains("nexus: complete: 3 classes, "), run.err());
        assertTrue(run.err().contains(" findings, 0 diagnostics"), run.err());
    }

    @Test
    void onlyTheFirstTwentyFiveDiagnosticsArePrinted() {
        Run atLimit = run("inspect", hostileJar(25).toString(), "--classes");
        assertEquals(25, atLimit.err().lines().filter(line -> line.contains("UNSAFE_ENTRY_NAME")).count());
        assertFalse(atLimit.err().contains("more diagnostics are in the report"), atLimit.err());

        Run above = run("inspect", hostileJar(30).toString(), "--classes");
        assertEquals(25, above.err().lines().filter(line -> line.contains("UNSAFE_ENTRY_NAME")).count());
        assertTrue(above.err().contains("nexus: 5 more diagnostics are in the report"), above.err());
        assertTrue(above.err().contains("[../x00.bin]"), above.err());
    }

    @Test
    void fileCommandsPrintTheirOutputPathAndReturnThePartialCode() {
        String jar = hostileJar(1).toString();
        Path graph = temp.resolve("calls.graphml");
        Path report = temp.resolve("report.md");
        Path directory = temp.resolve("all");

        Run graphRun = run("graph", jar, "--out", graph.toString());
        assertEquals(3, graphRun.code());
        assertTrue(graphRun.out().contains(graph.toString()), graphRun.out());
        assertTrue(Files.isRegularFile(graph));

        Run reportRun = run("report", jar, "--out", report.toString());
        assertEquals(3, reportRun.code());
        assertTrue(reportRun.out().contains(report.toString()), reportRun.out());
        assertTrue(Files.isRegularFile(report));

        assertEquals(3, run("analyze", jar, "--out", directory.toString()).code());
        assertEquals(3, run("inspect", jar, "--classes").code());
    }

    private static void assertRejected(String message, Supplier<Object> action) {
        assertEquals(message, assertThrows(IllegalArgumentException.class, action::get).getMessage());
    }

    private Path simpleJar() {
        return Fixtures.write(temp.resolve("input"), "simple.jar", Fixtures.simpleJar().build());
    }

    /** A valid class plus {@code count} entries whose names try to leave the archive. */
    private Path hostileJar(int count) {
        JarBuilder builder = new JarBuilder().manifest().fixtureClass("", Fixtures.SHAPE);
        for (int index = 0; index < count; index++) {
            builder.add(String.format("../x%02d.bin", index), "x");
        }
        return Fixtures.write(temp.resolve("input"), "hostile-" + count + ".jar", builder.build());
    }

    private static Run run(String... args) {
        StringWriter out = new StringWriter();
        StringWriter err = new StringWriter();
        int code = NexusCli.run(args, new PrintWriter(out), new PrintWriter(err));
        return new Run(code, out.toString(), err.toString());
    }
}
