package dev.nexus.cli;

import dev.nexus.domain.AnalysisResult;
import dev.nexus.export.JsonExporter;
import dev.nexus.export.MarkdownExporter;
import dev.nexus.infrastructure.SafeFileWriter;
import java.nio.file.Path;
import java.util.List;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

@Command(name = "report", mixinStandardHelpOptions = true, description = "Write a single report file.")
final class ReportCommand extends AnalysisCommand {

    enum Format {
        markdown, json
    }

    @Option(names = "--format", paramLabel = "<format>", defaultValue = "markdown",
            description = "markdown or json. Default: ${DEFAULT-VALUE}.")
    Format format;

    @Option(names = "--out", required = true, paramLabel = "<file>", description = "Output file.")
    Path outFile;

    @Option(names = "--overwrite", description = "Replace the output file if it exists.")
    boolean overwrite;

    @Override
    public Integer call() throws Exception {
        SafeFileWriter.requireWritable(List.of(outFile), overwrite);
        AnalysisResult result = analyze();
        byte[] content = format == Format.json ? new JsonExporter().export(result)
                : new MarkdownExporter().export(result);
        SafeFileWriter.write(outFile, content, overwrite);
        out().println(outFile);
        return finish(result);
    }
}
