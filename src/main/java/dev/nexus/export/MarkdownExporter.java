package dev.nexus.export;

import dev.nexus.domain.AnalysisResult;
import dev.nexus.domain.CallEdge;
import dev.nexus.domain.CallKind;
import dev.nexus.domain.ClassInfo;
import dev.nexus.domain.Dependency;
import dev.nexus.domain.Diagnostic;
import dev.nexus.domain.Evidence;
import dev.nexus.domain.Finding;
import dev.nexus.infrastructure.ToolInfo;
import java.nio.charset.StandardCharsets;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Writes a human-readable summary. Every value that originates in the artifact is escaped, so the report holds no
 * raw HTML, scripts or links. Long sections are capped; the JSON report is the complete record.
 */
public final class MarkdownExporter {

    private static final int MAX_ROWS = 500;

    public byte[] export(AnalysisResult result) {
        StringBuilder out = new StringBuilder();
        out.append("# NEXUS report: ").append(esc(result.artifact().fileName())).append("\n\n");
        out.append("Static analysis only. The artifact was not executed.");
        if (result.partial()) {
            out.append(" **This result is partial; see Diagnostics.**");
        }
        out.append("\n\n");

        artifact(out, result);
        summary(out, result);
        endpoints(out, result);
        indicators(out, result);
        dependencies(out, result);
        classes(out, result);
        diagnostics(out, result);

        out.append("## Limitations\n\n");
        for (String limitation : result.limitations()) {
            out.append("- ").append(esc(limitation)).append('\n');
        }
        return out.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static void artifact(StringBuilder out, AnalysisResult result) {
        out.append("## Artifact\n\n");
        out.append("| Property | Value |\n|---|---|\n");
        row(out, "File", esc(result.artifact().fileName()));
        row(out, "SHA-256", result.artifact().sha256());
        row(out, "Size (bytes)", String.valueOf(result.artifact().sizeBytes()));
        row(out, "Layout", result.artifact().layout().name());
        row(out, "Multi-release", String.valueOf(result.artifact().multiRelease()));
        row(out, "Target Java", String.valueOf(result.options().targetJava()));
        row(out, "Libraries analyzed", String.valueOf(result.options().includeLibs()));
        row(out, "Manifest", result.artifact().manifest() == null ? "none"
                : result.artifact().manifest().size() + " main attributes");
        row(out, "Tool", ToolInfo.NAME + " " + esc(ToolInfo.version()) + ", schema " + result.schemaVersion());
        out.append('\n');
    }

    private static void summary(StringBuilder out, AnalysisResult result) {
        Map<CallKind, Integer> byKind = new EnumMap<>(CallKind.class);
        for (CallEdge edge : result.callEdges()) {
            byKind.merge(edge.kind(), 1, Integer::sum);
        }
        out.append("## Summary\n\n");
        out.append("| Item | Count |\n|---|---|\n");
        row(out, "Classes", String.valueOf(result.classes().size()));
        row(out, "Methods", String.valueOf(result.classes().stream().mapToInt(c -> c.methods().size()).sum()));
        row(out, "Fields", String.valueOf(result.classes().stream().mapToInt(c -> c.fields().size()).sum()));
        row(out, "Call references", String.valueOf(result.callEdges().size()));
        for (CallKind kind : CallKind.values()) {
            row(out, "Call references: " + esc(kind.name()), String.valueOf(byKind.getOrDefault(kind, 0)));
        }
        row(out, "Dependencies", String.valueOf(result.dependencies().size()));
        row(out, "Findings", String.valueOf(result.findings().size()));
        row(out, "Diagnostics", String.valueOf(result.diagnostics().size()));
        out.append('\n');
    }

    private static void endpoints(StringBuilder out, AnalysisResult result) {
        List<Finding> endpoints = result.findings().stream()
                .filter(f -> f.kind().equals(Finding.DECLARED_ENDPOINT)).toList();
        out.append("## Declared endpoints\n\n");
        if (endpoints.isEmpty()) {
            out.append("No supported request mapping annotation was found.\n\n");
            return;
        }
        out.append("Declared mappings as read from annotations, not verified runtime routes.\n\n");
        out.append("| HTTP method | Path | Handler | Status |\n|---|---|---|---|\n");
        for (Finding finding : capped(endpoints)) {
            out.append("| ").append(esc(text(finding.value().get("httpMethod"))))
                    .append(" | ").append(esc(text(finding.value().get("path"))))
                    .append(" | ").append(esc(finding.subject()))
                    .append(" | ").append(finding.status().name()).append(" |\n");
        }
        note(out, endpoints.size());
    }

    private static void indicators(StringBuilder out, AnalysisResult result) {
        List<Finding> indicators = result.findings().stream()
                .filter(f -> !f.kind().equals(Finding.DECLARED_ENDPOINT)).toList();
        out.append("## Technical indicators\n\n");
        if (indicators.isEmpty()) {
            out.append("None found.\n\n");
            return;
        }
        out.append("Static observations. They do not confirm executed queries or business rules.\n\n");
        out.append("| Kind | Where | Line | Detail |\n|---|---|---|---|\n");
        for (Finding finding : capped(indicators)) {
            Evidence evidence = finding.evidence().get(0);
            out.append("| ").append(esc(finding.kind()))
                    .append(" | ").append(esc(finding.subject()))
                    .append(" | ").append(evidence.sourceLine() == null ? "unknown" : evidence.sourceLine())
                    .append(" | ").append(esc(detail(finding))).append(" |\n");
        }
        note(out, indicators.size());
    }

    private static void dependencies(StringBuilder out, AnalysisResult result) {
        out.append("## Dependencies\n\n");
        if (result.dependencies().isEmpty()) {
            out.append("No nested library, embedded coordinates or manifest class path was found.\n\n");
        } else {
            out.append("| Role | Name | Coordinates | Status | Source |\n|---|---|---|---|---|\n");
            for (Dependency dependency : capped(result.dependencies())) {
                out.append("| ").append(esc(dependency.role()))
                        .append(" | ").append(esc(text(dependency.name())))
                        .append(" | ").append(esc(text(dependency.groupId()) + ":" + text(dependency.artifactId())
                                + ":" + text(dependency.version())))
                        .append(" | ").append(dependency.coordinatesStatus().name())
                        .append(" | ").append(esc(dependency.coordinatesSource())).append(" |\n");
            }
            note(out, result.dependencies().size());
        }
        long external = result.externalPackages().stream().filter(p -> !p.jdk()).count();
        out.append("Referenced packages not defined in the analyzed classes: ")
                .append(result.externalPackages().size()).append(" (").append(external)
                .append(" outside java.* and jdk.*). See the JSON report for the list.\n\n");
    }

    private static void classes(StringBuilder out, AnalysisResult result) {
        out.append("## Classes\n\n");
        if (result.classes().isEmpty()) {
            out.append("No class was analyzed.\n\n");
            return;
        }
        out.append("| Class | Origin | Release | Class file version | Fields | Methods | Entry |\n");
        out.append("|---|---|---|---|---|---|---|\n");
        for (ClassInfo info : capped(result.classes())) {
            out.append("| ").append(esc(info.name()))
                    .append(" | ").append(info.origin().name())
                    .append(" | ").append(info.release() == null ? "base" : info.release())
                    .append(" | ").append(info.majorVersion()).append('.').append(info.minorVersion())
                    .append(" | ").append(info.fields().size())
                    .append(" | ").append(info.methods().size())
                    .append(" | ").append(esc(info.entry())).append(" |\n");
        }
        note(out, result.classes().size());
    }

    private static void diagnostics(StringBuilder out, AnalysisResult result) {
        out.append("## Diagnostics\n\n");
        if (result.diagnostics().isEmpty()) {
            out.append("None.\n\n");
            return;
        }
        out.append("| Severity | Code | Entry | Message |\n|---|---|---|---|\n");
        for (Diagnostic diagnostic : capped(result.diagnostics())) {
            out.append("| ").append(diagnostic.severity().name())
                    .append(" | ").append(esc(diagnostic.code()))
                    .append(" | ").append(esc(text(diagnostic.entry())))
                    .append(" | ").append(esc(diagnostic.message())).append(" |\n");
        }
        note(out, result.diagnostics().size());
    }

    private static String detail(Finding finding) {
        Map<String, Object> value = finding.value();
        return switch (finding.kind()) {
            case Finding.SQL_STRING -> text(value.get("sql"));
            case Finding.SQL_INJECTION_CANDIDATE, Finding.PATH_TRAVERSAL_CANDIDATE, Finding.SSRF_CANDIDATE,
                    Finding.COMMAND_INJECTION_CANDIDATE ->
                    text(value.get("sink")) + " " + text(value.get("construction"));
            case Finding.QUERY_ANNOTATION -> text(value.get("annotation")) + " " + text(value.get("query"));
            case Finding.TRANSACTIONAL_ANNOTATION -> text(value.get("annotation"));
            case Finding.WEAK_CRYPTO_CANDIDATE, Finding.WEAK_RANDOM_CANDIDATE, Finding.INSECURE_COOKIE_CANDIDATE ->
                    text(value.get("api"));
            case Finding.HARDCODED_SECRET_CANDIDATE -> text(value.get("api")) + " (value redacted, "
                    + text(value.get("constantLength")) + " characters)";
            default -> text(value.get("owner")) + "#" + text(value.get("name")) + text(value.get("descriptor"));
        };
    }

    private static <T> List<T> capped(List<T> items) {
        return items.size() > MAX_ROWS ? items.subList(0, MAX_ROWS) : items;
    }

    private static void note(StringBuilder out, int total) {
        out.append('\n');
        if (total > MAX_ROWS) {
            out.append("Showing the first ").append(MAX_ROWS).append(" of ").append(total)
                    .append(" rows. The JSON report is complete.\n\n");
        }
    }

    private static void row(StringBuilder out, String name, String value) {
        out.append("| ").append(name).append(" | ").append(value).append(" |\n");
    }

    private static String text(Object value) {
        return value == null ? "unknown" : String.valueOf(value);
    }

    private static String esc(String text) {
        return TextSanitizer.markdown(text);
    }
}
