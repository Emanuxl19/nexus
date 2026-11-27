package dev.nexus.cli;

import dev.nexus.analysis.CallGraphBuilder;
import dev.nexus.domain.AnalysisResult;
import dev.nexus.export.GraphMlExporter;
import dev.nexus.export.JsonExporter;
import dev.nexus.export.MarkdownExporter;
import dev.nexus.infrastructure.SafeFileWriter;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

@Command(name = "analyze", mixinStandardHelpOptions = true,
        description = "Analyze an artifact and write reports into a directory.")
final class AnalyzeCommand extends AnalysisCommand {

    static final String JSON_FILE = "nexus-report.json";
    static final String MARKDOWN_FILE = "nexus-report.md";
    static final String GRAPHML_FILE = "nexus-callgraph.graphml";

    enum Format {
        json, markdown, all
    }

    @Option(names = "--out", required = true, paramLabel = "<dir>", description = "Directory for the reports.")
    Path outDir;

    @Option(names = "--format", paramLabel = "<format>", defaultValue = "all",
            description = "json, markdown or all (JSON, Markdown and GraphML). Default: ${DEFAULT-VALUE}.")
    Format format;

    @Option(names = "--overwrite", description = "Replace report files that already exist.")
    boolean overwrite;

    @Override
    public Integer call() throws Exception {
        boolean json = format != Format.markdown;
        boolean markdown = format != Format.json;
        boolean graph = format == Format.all;

        Map<Path, byte[]> outputs = new LinkedHashMap<>();
        if (json) {
            outputs.put(outDir.resolve(JSON_FILE), null);
        }
        if (markdown) {
            outputs.put(outDir.resolve(MARKDOWN_FILE), null);
        }
        if (graph) {
            outputs.put(outDir.resolve(GRAPHML_FILE), null);
        }
        // Checked before analyzing so a refused output costs nothing and leaves no half-written set of reports.
        SafeFileWriter.requireWritable(List.copyOf(outputs.keySet()), overwrite);

        AnalysisResult result = analyze();
        if (json) {
            outputs.put(outDir.resolve(JSON_FILE), new JsonExporter().export(result));
        }
        if (markdown) {
            outputs.put(outDir.resolve(MARKDOWN_FILE), new MarkdownExporter().export(result));
        }
        if (graph) {
            outputs.put(outDir.resolve(GRAPHML_FILE),
                    new GraphMlExporter().export(new CallGraphBuilder().build(result)));
        }
        for (Map.Entry<Path, byte[]> output : outputs.entrySet()) {
            SafeFileWriter.write(output.getKey(), output.getValue(), overwrite);
            out().println(output.getKey());
        }
        return finish(result);
    }
}
