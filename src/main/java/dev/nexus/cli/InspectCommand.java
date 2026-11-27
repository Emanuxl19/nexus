package dev.nexus.cli;

import dev.nexus.domain.AnalysisResult;
import dev.nexus.domain.CallEdge;
import dev.nexus.domain.CallSite;
import dev.nexus.domain.ClassInfo;
import dev.nexus.domain.Dependency;
import dev.nexus.domain.Finding;
import dev.nexus.export.TextSanitizer;
import java.io.PrintWriter;
import picocli.CommandLine.ArgGroup;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

@Command(name = "inspect", mixinStandardHelpOptions = true,
        description = "Print one view of an artifact to standard output as tab-separated lines.")
final class InspectCommand extends AnalysisCommand {

    static final class View {

        @Option(names = "--classes", description = "Class, origin and entry.")
        boolean classes;

        @Option(names = "--endpoints", description = "HTTP method, declared path and handler method.")
        boolean endpoints;

        @Option(names = "--dependencies", description = "Role, coordinates, status and entry.")
        boolean dependencies;

        @Option(names = "--calls", description = "Kind, resolution, caller, target, instruction and line.")
        boolean calls;
    }

    @ArgGroup(exclusive = true, multiplicity = "1")
    View view;

    @Override
    public Integer call() {
        AnalysisResult result = analyze();
        PrintWriter out = out();
        if (view.classes) {
            for (ClassInfo info : result.classes()) {
                line(out, info.name(), info.origin().name(), info.entry());
            }
        } else if (view.endpoints) {
            for (Finding finding : result.findings()) {
                if (finding.kind().equals(Finding.DECLARED_ENDPOINT)) {
                    line(out, String.valueOf(finding.value().get("httpMethod")),
                            String.valueOf(finding.value().get("path")), finding.subject());
                }
            }
        } else if (view.dependencies) {
            for (Dependency dependency : result.dependencies()) {
                line(out, dependency.role(),
                        text(dependency.groupId()) + ":" + text(dependency.artifactId()) + ":"
                                + text(dependency.version()),
                        dependency.coordinatesStatus().name(), text(dependency.name()), text(dependency.entry()));
            }
        } else {
            for (CallEdge edge : result.callEdges()) {
                CallSite site = edge.site();
                String target = site.owner() == null
                        ? "invokedynamic " + site.name() + site.descriptor()
                        : site.owner() + "#" + site.name() + site.descriptor();
                line(out, edge.kind().name(), edge.resolution().name(), site.caller().display(), target,
                        "@" + site.instructionOrdinal(),
                        site.sourceLine() == null ? "line=unknown" : "line=" + site.sourceLine());
            }
        }
        return finish(result);
    }

    private static void line(PrintWriter out, String... cells) {
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < cells.length; i++) {
            if (i > 0) {
                text.append('\t');
            }
            text.append(TextSanitizer.visible(cells[i]));
        }
        out.println(text);
    }

    private static String text(String value) {
        return value == null ? "unknown" : value;
    }
}
