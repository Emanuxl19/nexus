package dev.nexus.cli;

import dev.nexus.application.ClassFileCollector;
import dev.nexus.application.ClassFileCollector.ClassFiles;
import dev.nexus.decompile.DecompileService;
import dev.nexus.decompile.DecompiledClass;
import dev.nexus.decompile.SourceDecompiler;
import dev.nexus.decompile.VineflowerDecompiler;
import dev.nexus.domain.Diagnostic;
import dev.nexus.export.TextSanitizer;
import dev.nexus.infrastructure.DiagnosticLog;
import dev.nexus.infrastructure.SafeFileWriter;
import dev.nexus.infrastructure.ToolInfo;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.ParameterException;

@Command(name = "decompile", mixinStandardHelpOptions = true,
        description = {"Write a decompiled view of named classes, one .java file per class.",
                "The text is a reconstruction by a third-party decompiler, not the original source, and it is NOT"
                        + " redacted: every string constant of the class appears in it. The class is read as data"
                        + " and is never loaded or run."})
final class DecompileCommand extends AnalysisCommand {

    static final int MAX_CLASSES = 50;

    /** The name plus ".java" has to fit in one file name. */
    private static final int MAX_NAME_LENGTH = 200;

    @Option(names = "--class", paramLabel = "<name>",
            description = "Qualified name of a top-level class, e.g. com.acme.Orders. Repeatable, at most "
                    + MAX_CLASSES + ". May be omitted when the input is a single .class file.")
    List<String> classNames = new ArrayList<>();

    @Option(names = "--out", required = true, paramLabel = "<dir>", description = "Output directory.")
    Path outDir;

    @Option(names = "--overwrite", description = "Replace output files that exist.")
    boolean overwrite;

    @Option(names = "--decompile-timeout-seconds", paramLabel = "<seconds>", defaultValue = "30",
            description = "Time allowed per class (default: ${DEFAULT-VALUE}). After a class exceeds it, no"
                    + " further class is decompiled.")
    int timeoutSeconds;


    private final SourceDecompiler decompiler = new VineflowerDecompiler();

    @Override
    public Integer call() throws Exception {
        Set<String> wanted = new TreeSet<>(classNames);
        for (String name : wanted) {
            if (!validClassName(name)) {
                throw new ParameterException(spec.commandLine(), "Invalid class name: " + TextSanitizer.visible(name));
            }
        }
        if (wanted.size() > MAX_CLASSES) {
            throw new ParameterException(spec.commandLine(), "At most " + MAX_CLASSES + " classes per run");
        }
        if (timeoutSeconds < 1 || timeoutSeconds > 3_600) {
            throw new ParameterException(spec.commandLine(), "Decompile timeout must be between 1 and 3600 seconds");
        }
        List<Path> targets = new ArrayList<>();
        for (String name : wanted) {
            targets.add(outDir.resolve(name + ".java"));
        }
        SafeFileWriter.requireWritable(targets, overwrite);

        var options = options();
        DiagnosticLog log = new DiagnosticLog(options.limits().maxDiagnostics());
        List<ClassFiles> collected = new ClassFileCollector().collect(file, options, wanted, log);
        List<DecompileService.Request> requests = new ArrayList<>();
        for (ClassFiles item : collected) {
            requests.add(new DecompileService.Request(item.className(), item.entry(), item.files()));
        }
        List<DecompiledClass> results = new DecompileService(decompiler, timeoutSeconds * 1000L)
                .decompile(requests, log);

        int written = 0;
        for (DecompiledClass result : results) {
            if (result.source() != null && validClassName(result.className())) {
                Path target = outDir.resolve(result.className() + ".java");
                String text = header(result) + TextSanitizer.wellFormed(result.source());
                SafeFileWriter.write(target, text.getBytes(StandardCharsets.UTF_8), overwrite);
                out().println(target);
                written++;
            }
        }

        PrintWriter err = spec.commandLine().getErr();
        for (Diagnostic diagnostic : log.sorted()) {
            err.println("nexus: " + diagnostic.severity() + " " + diagnostic.code()
                    + (diagnostic.entry() == null ? "" : " [" + TextSanitizer.visible(diagnostic.entry()) + "]")
                    + ": " + TextSanitizer.visible(diagnostic.message()));
        }
        err.println("nexus: " + (log.hasErrors() ? "partial result" : "complete") + ": " + written
                + " classes decompiled, " + log.sorted().size() + " diagnostics");
        return log.hasErrors() ? NexusCli.EXIT_PARTIAL : NexusCli.EXIT_OK;
    }

    /**
     * Dot-separated segments of letters, digits, underscore and dollar sign. The name becomes a file name, so
     * nothing that could act as a path is accepted.
     */
    static boolean validClassName(String name) {
        if (name.isEmpty() || name.length() > MAX_NAME_LENGTH) {
            return false;
        }
        boolean segmentStart = true;
        for (int index = 0; index < name.length(); index++) {
            char current = name.charAt(index);
            if (current == '.') {
                if (segmentStart) {
                    return false;
                }
                segmentStart = true;
            } else if (Character.isLetterOrDigit(current) || current == '_' || current == '$') {
                segmentStart = false;
            } else {
                return false;
            }
        }
        return !segmentStart;
    }

    /** Line comments only, with control characters made visible, so nothing from the artifact can end the comment. */
    private String header(DecompiledClass result) {
        return "// Decompiled by " + ToolInfo.NAME + " " + ToolInfo.version() + " with " + decompiler.description()
                + ".\n// Entry: " + TextSanitizer.visible(result.entry()) + " of "
                + TextSanitizer.visible(String.valueOf(file.getFileName()))
                + "\n// A reconstruction, not the original source. Not redacted: string constants appear as stored."
                + "\n\n";
    }
}
