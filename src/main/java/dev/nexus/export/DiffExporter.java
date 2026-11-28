package dev.nexus.export;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.util.DefaultIndenter;
import com.fasterxml.jackson.core.util.DefaultPrettyPrinter;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import dev.nexus.domain.ArtifactDiff;
import dev.nexus.domain.ArtifactInfo;
import dev.nexus.domain.ClassChange;
import dev.nexus.domain.DependencyChange;
import dev.nexus.domain.EndpointChange;
import dev.nexus.domain.MemberChange;
import dev.nexus.infrastructure.ToolInfo;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * Writes the comparison of two artifacts as JSON or Markdown. Like the analysis reports, the output carries no
 * timestamp or absolute path, and every text that comes from an artifact is sanitised or escaped.
 */
public final class DiffExporter {

    private static final JsonNodeFactory NODES = JsonNodeFactory.instance;
    private static final int MAX_ROWS = 500;

    public byte[] json(ArtifactDiff diff) {
        ObjectNode root = NODES.objectNode();
        root.put("schemaVersion", diff.schemaVersion());
        ObjectNode tool = root.putObject("tool");
        tool.put("name", ToolInfo.NAME);
        tool.put("version", ToolInfo.version());
        root.set("old", artifact(diff.oldArtifact(), diff.oldPartial()));
        root.set("new", artifact(diff.newArtifact(), diff.newPartial()));
        ObjectNode options = root.putObject("options");
        options.put("targetJava", diff.options().targetJava());
        options.put("includeLibs", diff.options().includeLibs());
        root.put("identical", diff.identical());

        ObjectNode summary = root.putObject("summary");
        summary.put("addedClasses", diff.addedClasses().size());
        summary.put("removedClasses", diff.removedClasses().size());
        summary.put("changedClasses", diff.changedClasses().size());
        summary.put("unchangedClasses", diff.unchangedClasses());
        summary.put("ambiguousClasses", diff.ambiguousClasses().size());
        summary.put("endpointChanges", diff.endpointChanges().size());
        summary.put("dependencyChanges", diff.dependencyChanges().size());

        root.set("addedClasses", strings(diff.addedClasses()));
        root.set("removedClasses", strings(diff.removedClasses()));
        ArrayNode changed = root.putArray("changedClasses");
        for (ClassChange change : diff.changedClasses()) {
            ObjectNode node = changed.addObject();
            put(node, "name", change.name());
            ArrayNode members = node.putArray("changes");
            for (MemberChange member : change.changes()) {
                ObjectNode memberNode = members.addObject();
                memberNode.put("change", member.change());
                memberNode.put("member", member.member());
                put(memberNode, "signature", member.signature());
                put(memberNode, "detail", member.detail());
            }
        }
        root.set("ambiguousClasses", strings(diff.ambiguousClasses()));
        ArrayNode endpoints = root.putArray("endpointChanges");
        for (EndpointChange endpoint : diff.endpointChanges()) {
            ObjectNode node = endpoints.addObject();
            node.put("change", endpoint.change());
            put(node, "httpMethod", endpoint.httpMethod());
            put(node, "path", endpoint.path());
            put(node, "handler", endpoint.handler());
        }
        ArrayNode dependencies = root.putArray("dependencyChanges");
        for (DependencyChange dependency : diff.dependencyChanges()) {
            ObjectNode node = dependencies.addObject();
            node.put("change", dependency.change());
            node.put("role", dependency.role());
            put(node, "key", dependency.key());
            put(node, "oldVersion", dependency.oldVersion());
            put(node, "newVersion", dependency.newVersion());
        }
        root.set("limitations", strings(diff.limitations()));

        DefaultIndenter indenter = new DefaultIndenter("  ", "\n");
        DefaultPrettyPrinter printer = new DefaultPrettyPrinter();
        printer.indentObjectsWith(indenter);
        printer.indentArraysWith(indenter);
        try {
            String json = new ObjectMapper().writer(printer).writeValueAsString(root);
            return (json + "\n").getBytes(StandardCharsets.UTF_8);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("comparison could not be serialized", e);
        }
    }

    public byte[] markdown(ArtifactDiff diff) {
        StringBuilder out = new StringBuilder();
        out.append("# NEXUS comparison: ").append(esc(diff.oldArtifact().fileName())).append(" -> ")
                .append(esc(diff.newArtifact().fileName())).append("\n\n");
        out.append("Static analysis only. Neither artifact was executed.");
        if (diff.oldPartial() || diff.newPartial()) {
            out.append(" **At least one analysis was partial, so differences may be missing.**");
        }
        out.append("\n\n");

        out.append("## Artifacts\n\n| | File | SHA-256 | Size (bytes) | Layout | Analysis |\n|---|---|---|---|---|---|\n");
        artifactRow(out, "Old", diff.oldArtifact(), diff.oldPartial());
        artifactRow(out, "New", diff.newArtifact(), diff.newPartial());
        out.append("\nTool: ").append(ToolInfo.NAME).append(' ').append(esc(ToolInfo.version()))
                .append(", comparison schema ").append(diff.schemaVersion()).append("\n\n");

        out.append("## Summary\n\n| Item | Count |\n|---|---|\n");
        row(out, "Classes added", diff.addedClasses().size());
        row(out, "Classes removed", diff.removedClasses().size());
        row(out, "Classes changed", diff.changedClasses().size());
        row(out, "Classes unchanged", diff.unchangedClasses());
        row(out, "Classes not compared (defined more than once)", diff.ambiguousClasses().size());
        row(out, "Endpoint changes", diff.endpointChanges().size());
        row(out, "Dependency changes", diff.dependencyChanges().size());
        out.append('\n');
        if (diff.identical()) {
            out.append("The two analyses reported no difference.\n\n");
        }

        out.append("## Endpoints\n\n");
        if (diff.endpointChanges().isEmpty()) {
            out.append("No declared endpoint was added or removed.\n\n");
        } else {
            out.append("| Change | HTTP method | Path | Handler |\n|---|---|---|---|\n");
            for (EndpointChange endpoint : capped(diff.endpointChanges())) {
                out.append("| ").append(endpoint.change()).append(" | ").append(esc(endpoint.httpMethod()))
                        .append(" | ").append(esc(endpoint.path())).append(" | ").append(esc(endpoint.handler()))
                        .append(" |\n");
            }
            note(out, diff.endpointChanges().size());
        }

        out.append("## Dependencies\n\n");
        if (diff.dependencyChanges().isEmpty()) {
            out.append("No dependency indication changed.\n\n");
        } else {
            out.append("| Change | Role | Dependency | Old version | New version |\n|---|---|---|---|---|\n");
            for (DependencyChange dependency : capped(diff.dependencyChanges())) {
                out.append("| ").append(dependency.change()).append(" | ").append(dependency.role()).append(" | ")
                        .append(esc(dependency.key())).append(" | ").append(esc(text(dependency.oldVersion())))
                        .append(" | ").append(esc(text(dependency.newVersion()))).append(" |\n");
            }
            note(out, diff.dependencyChanges().size());
        }

        names(out, "Classes added", diff.addedClasses());
        names(out, "Classes removed", diff.removedClasses());

        out.append("## Classes changed\n\n");
        if (diff.changedClasses().isEmpty()) {
            out.append("None.\n\n");
        } else {
            out.append("| Class | Change | Member | Signature | Detail |\n|---|---|---|---|---|\n");
            int rows = 0;
            int total = 0;
            for (ClassChange change : diff.changedClasses()) {
                for (MemberChange member : change.changes()) {
                    total++;
                    if (rows < MAX_ROWS) {
                        rows++;
                        out.append("| ").append(esc(change.name())).append(" | ").append(member.change())
                                .append(" | ").append(member.member()).append(" | ")
                                .append(esc(text(member.signature()))).append(" | ")
                                .append(esc(text(member.detail()))).append(" |\n");
                    }
                }
            }
            note(out, total);
        }

        names(out, "Classes not compared", diff.ambiguousClasses());

        out.append("## Limitations\n\n");
        for (String limitation : diff.limitations()) {
            out.append("- ").append(esc(limitation)).append('\n');
        }
        return out.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static ObjectNode artifact(ArtifactInfo artifact, boolean partial) {
        ObjectNode node = NODES.objectNode();
        put(node, "fileName", artifact.fileName());
        node.put("sha256", artifact.sha256());
        node.put("sizeBytes", artifact.sizeBytes());
        node.put("layout", artifact.layout().name());
        node.put("partial", partial);
        return node;
    }

    private static void artifactRow(StringBuilder out, String label, ArtifactInfo artifact, boolean partial) {
        out.append("| ").append(label).append(" | ").append(esc(artifact.fileName())).append(" | ")
                .append(artifact.sha256()).append(" | ").append(artifact.sizeBytes()).append(" | ")
                .append(artifact.layout().name()).append(" | ").append(partial ? "partial" : "complete")
                .append(" |\n");
    }

    private static void names(StringBuilder out, String title, List<String> names) {
        out.append("## ").append(title).append("\n\n");
        if (names.isEmpty()) {
            out.append("None.\n\n");
            return;
        }
        for (String name : capped(names)) {
            out.append("- ").append(esc(name)).append('\n');
        }
        note(out, names.size());
    }

    private static <T> List<T> capped(List<T> items) {
        return items.size() > MAX_ROWS ? items.subList(0, MAX_ROWS) : items;
    }

    private static void note(StringBuilder out, int total) {
        out.append('\n');
        if (total > MAX_ROWS) {
            out.append("Showing the first ").append(MAX_ROWS).append(" of ").append(total)
                    .append(" rows. The JSON comparison is complete.\n\n");
        }
    }

    private static void row(StringBuilder out, String name, int value) {
        out.append("| ").append(name).append(" | ").append(value).append(" |\n");
    }

    private static String text(String value) {
        return value == null ? "" : value;
    }

    private static String esc(String text) {
        return TextSanitizer.markdown(text);
    }

    private static ArrayNode strings(List<String> values) {
        ArrayNode array = NODES.arrayNode();
        values.forEach(item -> array.add(TextSanitizer.wellFormed(item)));
        return array;
    }

    private static void put(ObjectNode node, String name, String text) {
        node.put(name, text == null ? null : TextSanitizer.wellFormed(text));
    }
}
