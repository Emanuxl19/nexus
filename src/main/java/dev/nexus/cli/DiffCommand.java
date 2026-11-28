package dev.nexus.cli;

import dev.nexus.analysis.ArtifactComparator;
import dev.nexus.domain.AnalysisResult;
import dev.nexus.domain.ArtifactDiff;
import dev.nexus.export.DiffExporter;
import dev.nexus.infrastructure.SafeFileWriter;
import java.nio.file.Path;
import java.util.List;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;

@Command(name = "diff", mixinStandardHelpOptions = true,
        description = "Compare two artifacts: classes, members, declared endpoints and dependencies. The first"
                + " file is the old version, the second the new one.")
final class DiffCommand extends AnalysisCommand {

    enum Format {
        markdown, json
    }

    @Parameters(index = "1", paramLabel = "<new-file>", description = "JAR or .class file of the new version.")
    Path newFile;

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
        AnalysisResult oldResult = analyze(file);
        AnalysisResult newResult = analyze(newFile);
        ArtifactDiff diff = new ArtifactComparator().compare(oldResult, newResult);
        DiffExporter exporter = new DiffExporter();
        SafeFileWriter.write(outFile, format == Format.json ? exporter.json(diff) : exporter.markdown(diff),
                overwrite);
        out().println(outFile);
        int oldCode = finish(oldResult);
        int newCode = finish(newResult);
        spec.commandLine().getErr().println("nexus: comparison: " + diff.addedClasses().size() + " classes added, "
                + diff.removedClasses().size() + " removed, " + diff.changedClasses().size() + " changed, "
                + diff.endpointChanges().size() + " endpoint changes, " + diff.dependencyChanges().size()
                + " dependency changes");
        return Math.max(oldCode, newCode);
    }
}
