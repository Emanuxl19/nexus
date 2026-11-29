package dev.nexus.cli;

import dev.nexus.application.ArtifactAnalyzer;
import dev.nexus.domain.AnalysisLimits;
import dev.nexus.domain.AnalysisOptions;
import dev.nexus.domain.AnalysisResult;
import dev.nexus.domain.Diagnostic;
import dev.nexus.domain.FlowRules;
import dev.nexus.export.TextSanitizer;
import dev.nexus.infrastructure.FlowRulesReader;
import java.io.PrintWriter;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Callable;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.ParameterException;
import picocli.CommandLine.Parameters;
import picocli.CommandLine.Spec;

/** Options and behaviour shared by every command that analyzes an artifact. */
abstract class AnalysisCommand implements Callable<Integer> {

    private static final int MAX_PRINTED_DIAGNOSTICS = 25;

    @Spec
    CommandSpec spec;

    @Parameters(index = "0", paramLabel = "<file>", description = "JAR or .class file to analyze.")
    Path file;

    @Option(names = "--target-java", paramLabel = "<release>", defaultValue = "21",
            description = "Java release used to select multi-release entries (default: ${DEFAULT-VALUE}).")
    int targetJava;

    @Option(names = "--include-libs",
            description = "Also analyze classes of nested libraries (they are always inventoried).")
    boolean includeLibs;

    @Option(names = "--max-input-bytes", paramLabel = "<bytes>", description = "Maximum input file size.")
    Long maxInputBytes;

    @Option(names = "--max-entries", paramLabel = "<count>",
            description = "Maximum number of entries per archive; each nested library is counted on its own.")
    Integer maxEntries;

    @Option(names = "--max-entry-bytes", paramLabel = "<bytes>", description = "Maximum size of one class entry.")
    Long maxEntryBytes;

    @Option(names = "--max-nested-jar-bytes", paramLabel = "<bytes>",
            description = "Maximum size of one nested library.")
    Long maxNestedJarBytes;

    @Option(names = "--max-total-bytes", paramLabel = "<bytes>",
            description = "Maximum cumulative uncompressed bytes read.")
    Long maxTotalBytes;

    @Option(names = "--max-nested-depth", paramLabel = "<0|1>",
            description = "How deep nested archives are opened (default: 1).")
    Integer maxNestedDepth;

    @Option(names = "--time-budget-seconds", paramLabel = "<seconds>",
            description = "Cooperative time budget for reading the artifact (default: 60).")
    Long timeBudgetSeconds;

    @Option(names = "--flow-rules", paramLabel = "<file>",
            description = "JSON file with extra inputs, SQL sinks and propagators for the data-flow analysis.")
    Path flowRulesFile;

    AnalysisResult analyze() {
        return analyze(file);
    }

    AnalysisResult analyze(Path artifact) {
        return new ArtifactAnalyzer(flowRules()).analyze(artifact, options());
    }

    /** Prints diagnostics to standard error and maps the result to an exit code. */
    int finish(AnalysisResult result) {
        PrintWriter err = spec.commandLine().getErr();
        List<Diagnostic> diagnostics = result.diagnostics();
        for (Diagnostic diagnostic : diagnostics.subList(0, Math.min(diagnostics.size(), MAX_PRINTED_DIAGNOSTICS))) {
            err.println("nexus: " + diagnostic.severity() + " " + diagnostic.code()
                    + (diagnostic.entry() == null ? "" : " [" + TextSanitizer.visible(diagnostic.entry()) + "]")
                    + ": " + TextSanitizer.visible(diagnostic.message()));
        }
        if (diagnostics.size() > MAX_PRINTED_DIAGNOSTICS) {
            err.println("nexus: " + (diagnostics.size() - MAX_PRINTED_DIAGNOSTICS)
                    + " more diagnostics are in the report");
        }
        err.println("nexus: " + (result.partial() ? "partial result" : "complete") + ": "
                + result.classes().size() + " classes, " + result.callEdges().size() + " call references, "
                + result.findings().size() + " findings, " + diagnostics.size() + " diagnostics");
        return result.partial() ? NexusCli.EXIT_PARTIAL : NexusCli.EXIT_OK;
    }

    PrintWriter out() {
        return spec.commandLine().getOut();
    }

    AnalysisOptions options() {
        try {
            AnalysisLimits limits = AnalysisLimits.defaults();
            if (maxInputBytes != null) {
                limits = limits.withMaxInputBytes(maxInputBytes);
            }
            if (maxEntries != null) {
                limits = limits.withMaxEntries(maxEntries);
            }
            if (maxEntryBytes != null) {
                limits = limits.withMaxEntryBytes(maxEntryBytes);
            }
            if (maxNestedJarBytes != null) {
                limits = limits.withMaxNestedJarBytes(maxNestedJarBytes);
            }
            if (maxTotalBytes != null) {
                limits = limits.withMaxTotalBytes(maxTotalBytes);
            }
            if (maxNestedDepth != null) {
                limits = limits.withMaxNestedDepth(maxNestedDepth);
            }
            if (timeBudgetSeconds != null) {
                if (timeBudgetSeconds < 0 || timeBudgetSeconds > 86_400) {
                    throw new IllegalArgumentException("time budget must be between 0 and 86400 seconds");
                }
                limits = limits.withTimeBudgetMillis(timeBudgetSeconds * 1000L);
            }
            return new AnalysisOptions(targetJava, includeLibs, limits);
        } catch (IllegalArgumentException e) {
            throw new ParameterException(spec.commandLine(), "Invalid option value: " + e.getMessage());
        }
    }

    private FlowRules loadedRules;

    FlowRules flowRules() {
        if (loadedRules != null) {
            return loadedRules;
        }
        if (flowRulesFile == null) {
            return FlowRules.none();
        }
        try {
            loadedRules = FlowRulesReader.read(flowRulesFile);
            return loadedRules;
        } catch (IllegalArgumentException e) {
            throw new ParameterException(spec.commandLine(), "Invalid flow rules: " + e.getMessage());
        }
    }
}
