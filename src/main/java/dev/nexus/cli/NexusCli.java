package dev.nexus.cli;

import dev.nexus.application.InputRejectedException;
import dev.nexus.export.TextSanitizer;
import dev.nexus.infrastructure.OutputRefusedException;
import dev.nexus.infrastructure.ToolInfo;
import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.IVersionProvider;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.ParameterException;
import picocli.CommandLine.Spec;

/**
 * Entry point. Exit codes: 0 complete, 1 unexpected error, 2 invalid usage (including refusing to replace an
 * existing output), 3 partial result, 4 input rejected. Results go to standard output, diagnostics to standard
 * error, both encoded as UTF-8.
 */
@Command(
        name = "nexus",
        mixinStandardHelpOptions = true,
        versionProvider = NexusCli.Version.class,
        description = "Static analysis of authorized JAR and .class files. The analyzed artifact is never executed.",
        subcommands = {AnalyzeCommand.class, InspectCommand.class, GraphCommand.class, ReportCommand.class,
                DiffCommand.class, DecompileCommand.class},
        footer = {"", "Exit codes: 0 complete, 1 unexpected error, 2 invalid usage, 3 partial result,"
                + " 4 input rejected."})
public final class NexusCli implements Runnable {

    public static final int EXIT_OK = 0;
    public static final int EXIT_ERROR = 1;
    public static final int EXIT_USAGE = 2;
    public static final int EXIT_PARTIAL = 3;
    public static final int EXIT_INPUT_REJECTED = 4;

    @Spec
    private CommandSpec spec;

    public static void main(String[] args) {
        PrintWriter out = utf8(FileDescriptor.out);
        PrintWriter err = utf8(FileDescriptor.err);
        System.exit(run(args, out, err));
    }

    public static int run(String[] args, PrintWriter out, PrintWriter err) {
        CommandLine commandLine = new CommandLine(new NexusCli());
        commandLine.setOut(out);
        commandLine.setErr(err);
        commandLine.setCaseInsensitiveEnumValuesAllowed(true);
        // Plain text always: output is meant to be piped and compared, and must not vary with the terminal.
        commandLine.setColorScheme(CommandLine.Help.defaultColorScheme(CommandLine.Help.Ansi.OFF));
        commandLine.setExecutionExceptionHandler((exception, cmd, parseResult) -> {
            PrintWriter stderr = cmd.getErr();
            if (exception instanceof InputRejectedException) {
                stderr.println("nexus: input rejected: " + TextSanitizer.visible(exception.getMessage()));
                return EXIT_INPUT_REJECTED;
            }
            if (exception instanceof OutputRefusedException) {
                stderr.println("nexus: " + TextSanitizer.visible(exception.getMessage()));
                return EXIT_USAGE;
            }
            stderr.println("nexus: unexpected error: " + exception.getClass().getName() + ": "
                    + TextSanitizer.visible(String.valueOf(exception.getMessage())));
            return EXIT_ERROR;
        });
        int code = commandLine.execute(args);
        out.flush();
        err.flush();
        return code;
    }

    @Override
    public void run() {
        throw new ParameterException(spec.commandLine(), "Missing command: analyze, inspect, graph, report, diff or decompile");
    }

    private static PrintWriter utf8(FileDescriptor descriptor) {
        return new PrintWriter(new OutputStreamWriter(new FileOutputStream(descriptor), StandardCharsets.UTF_8),
                true);
    }

    static final class Version implements IVersionProvider {

        @Override
        public String[] getVersion() {
            return new String[] {ToolInfo.NAME + " " + ToolInfo.version()};
        }
    }
}
