package dev.nexus.cli;

import dev.nexus.analysis.CallGraphBuilder;
import dev.nexus.domain.AnalysisResult;
import dev.nexus.export.GraphMlExporter;
import dev.nexus.infrastructure.SafeFileWriter;
import java.nio.file.Path;
import java.util.List;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

@Command(name = "graph", mixinStandardHelpOptions = true,
        description = "Write the graph of call references. Edges are symbolic references, not executions.")
final class GraphCommand extends AnalysisCommand {

    enum Format {
        graphml
    }

    @Option(names = "--format", paramLabel = "<format>", defaultValue = "graphml",
            description = "graphml (default).")
    Format format;

    @Option(names = "--out", required = true, paramLabel = "<file>", description = "Output file.")
    Path outFile;

    @Option(names = "--overwrite", description = "Replace the output file if it exists.")
    boolean overwrite;

    @Override
    public Integer call() throws Exception {
        SafeFileWriter.requireWritable(List.of(outFile), overwrite);
        AnalysisResult result = analyze();
        SafeFileWriter.write(outFile, new GraphMlExporter().export(new CallGraphBuilder().build(result)), overwrite);
        out().println(outFile);
        return finish(result);
    }
}
