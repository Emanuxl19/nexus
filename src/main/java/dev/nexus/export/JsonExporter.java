package dev.nexus.export;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.util.DefaultIndenter;
import com.fasterxml.jackson.core.util.DefaultPrettyPrinter;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import dev.nexus.domain.AnalysisLimits;
import dev.nexus.domain.AnalysisResult;
import dev.nexus.domain.AnnotationInfo;
import dev.nexus.domain.Bootstrap;
import dev.nexus.domain.CallEdge;
import dev.nexus.domain.CallSite;
import dev.nexus.domain.ClassInfo;
import dev.nexus.domain.Dependency;
import dev.nexus.domain.Diagnostic;
import dev.nexus.domain.Evidence;
import dev.nexus.domain.ExternalPackage;
import dev.nexus.domain.FieldInfo;
import dev.nexus.domain.Finding;
import dev.nexus.domain.MethodInfo;
import dev.nexus.infrastructure.ToolInfo;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

/**
 * Writes the versioned JSON report. The document is built explicitly so member order is fixed and nothing is
 * exported by accident; it carries no timestamps, so two runs over the same input produce identical bytes.
 */
public final class JsonExporter {

    private static final JsonNodeFactory NODES = JsonNodeFactory.instance;

    public byte[] export(AnalysisResult result) {
        ObjectNode root = NODES.objectNode();
        root.put("schemaVersion", result.schemaVersion());
        ObjectNode tool = root.putObject("tool");
        tool.put("name", ToolInfo.NAME);
        tool.put("version", ToolInfo.version());
        root.set("artifact", artifact(result));
        root.set("options", options(result));
        root.put("partial", result.partial());
        root.set("summary", summary(result));

        ArrayNode classes = root.putArray("classes");
        result.classes().forEach(info -> classes.add(classNode(info)));
        ArrayNode calls = root.putArray("callReferences");
        result.callEdges().forEach(edge -> calls.add(callNode(edge)));
        ArrayNode dependencies = root.putArray("dependencies");
        result.dependencies().forEach(dependency -> dependencies.add(dependencyNode(dependency)));
        ArrayNode packages = root.putArray("externalPackages");
        result.externalPackages().forEach(pkg -> packages.add(packageNode(pkg)));
        ArrayNode findings = root.putArray("findings");
        result.findings().forEach(finding -> findings.add(findingNode(finding)));
        ArrayNode diagnostics = root.putArray("diagnostics");
        result.diagnostics().forEach(diagnostic -> diagnostics.add(diagnosticNode(diagnostic)));
        root.set("limitations", strings(result.limitations()));

        DefaultIndenter indenter = new DefaultIndenter("  ", "\n");
        DefaultPrettyPrinter printer = new DefaultPrettyPrinter();
        printer.indentObjectsWith(indenter);
        printer.indentArraysWith(indenter);
        try {
            String json = new ObjectMapper().writer(printer).writeValueAsString(root);
            return (json + "\n").getBytes(StandardCharsets.UTF_8);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("report could not be serialized", e);
        }
    }

    private static ObjectNode artifact(AnalysisResult result) {
        ObjectNode node = NODES.objectNode();
        put(node, "fileName", result.artifact().fileName());
        node.put("sha256", result.artifact().sha256());
        node.put("sizeBytes", result.artifact().sizeBytes());
        node.put("layout", result.artifact().layout().name());
        node.put("multiRelease", result.artifact().multiRelease());
        if (result.artifact().manifest() == null) {
            node.putNull("manifest");
        } else {
            ObjectNode manifest = node.putObject("manifest");
            result.artifact().manifest().forEach((key, value) -> put(manifest, key, value));
        }
        return node;
    }

    private static ObjectNode options(AnalysisResult result) {
        AnalysisLimits limits = result.options().limits();
        ObjectNode node = NODES.objectNode();
        node.put("targetJava", result.options().targetJava());
        node.put("includeLibs", result.options().includeLibs());
        ObjectNode limitsNode = node.putObject("limits");
        limitsNode.put("maxInputBytes", limits.maxInputBytes());
        limitsNode.put("maxEntries", limits.maxEntries());
        limitsNode.put("maxEntryBytes", limits.maxEntryBytes());
        limitsNode.put("maxNestedJarBytes", limits.maxNestedJarBytes());
        limitsNode.put("maxTotalBytes", limits.maxTotalBytes());
        limitsNode.put("maxNestedDepth", limits.maxNestedDepth());
        limitsNode.put("timeBudgetMillis", limits.timeBudgetMillis());
        limitsNode.put("maxFindings", limits.maxFindings());
        limitsNode.put("maxCallEdges", limits.maxCallEdges());
        limitsNode.put("maxDiagnostics", limits.maxDiagnostics());
        return node;
    }

    private static ObjectNode summary(AnalysisResult result) {
        ObjectNode node = NODES.objectNode();
        node.put("classes", result.classes().size());
        node.put("methods", result.classes().stream().mapToInt(c -> c.methods().size()).sum());
        node.put("fields", result.classes().stream().mapToInt(c -> c.fields().size()).sum());
        node.put("callReferences", result.callEdges().size());
        node.put("dependencies", result.dependencies().size());
        node.put("findings", result.findings().size());
        node.put("diagnostics", result.diagnostics().size());
        return node;
    }

    private static ObjectNode classNode(ClassInfo info) {
        ObjectNode node = NODES.objectNode();
        put(node, "name", info.name());
        put(node, "entry", info.entry());
        node.put("origin", info.origin().name());
        node.put("release", info.release());
        node.put("majorVersion", info.majorVersion());
        node.put("minorVersion", info.minorVersion());
        node.put("accessFlags", info.accessFlags());
        node.set("modifiers", strings(info.modifiers()));
        put(node, "superName", info.superName());
        node.set("interfaces", strings(info.interfaces()));
        put(node, "signature", info.signature());
        put(node, "sourceFile", info.sourceFile());
        node.set("annotations", annotations(info.annotations()));
        ArrayNode fields = node.putArray("fields");
        for (FieldInfo field : info.fields()) {
            ObjectNode fieldNode = fields.addObject();
            put(fieldNode, "name", field.name());
            put(fieldNode, "descriptor", field.descriptor());
            put(fieldNode, "signature", field.signature());
            fieldNode.put("accessFlags", field.accessFlags());
            fieldNode.set("modifiers", strings(field.modifiers()));
            fieldNode.set("annotations", annotations(field.annotations()));
        }
        ArrayNode methods = node.putArray("methods");
        for (MethodInfo method : info.methods()) {
            ObjectNode methodNode = methods.addObject();
            put(methodNode, "name", method.name());
            put(methodNode, "descriptor", method.descriptor());
            put(methodNode, "signature", method.signature());
            methodNode.put("accessFlags", method.accessFlags());
            methodNode.set("modifiers", strings(method.modifiers()));
            methodNode.set("exceptions", strings(method.exceptions()));
            methodNode.set("annotations", annotations(method.annotations()));
            methodNode.put("hasCode", method.hasCode());
            methodNode.put("instructionCount", method.instructionCount());
            methodNode.put("firstLine", method.firstLine());
        }
        node.set("referencedTypes", strings(info.referencedTypes()));
        return node;
    }

    /** Annotation types are exported; their values are not, since they can hold arbitrary literals. */
    private static ArrayNode annotations(List<AnnotationInfo> annotations) {
        ArrayNode array = NODES.arrayNode();
        for (AnnotationInfo annotation : annotations) {
            ObjectNode node = array.addObject();
            put(node, "type", annotation.typeName());
            node.put("runtimeVisible", annotation.runtimeVisible());
        }
        return array;
    }

    private static ObjectNode callNode(CallEdge edge) {
        CallSite site = edge.site();
        ObjectNode node = NODES.objectNode();
        ObjectNode caller = node.putObject("caller");
        put(caller, "entry", site.caller().entry());
        put(caller, "className", site.caller().className());
        put(caller, "methodName", site.caller().name());
        put(caller, "descriptor", site.caller().descriptor());
        node.put("instructionOrdinal", site.instructionOrdinal());
        node.put("sourceLine", site.sourceLine());
        node.put("opcode", site.opcode());
        node.put("kind", edge.kind().name());
        node.put("resolution", edge.resolution().name());
        ObjectNode target = node.putObject("target");
        put(target, "owner", site.owner());
        put(target, "name", site.name());
        put(target, "descriptor", site.descriptor());
        put(target, "declaringClass", edge.declaringClass());
        put(target, "entry", edge.targetEntry());
        Bootstrap bootstrap = site.bootstrap();
        if (bootstrap == null) {
            node.putNull("bootstrap");
        } else {
            ObjectNode bootstrapNode = node.putObject("bootstrap");
            put(bootstrapNode, "owner", bootstrap.owner());
            put(bootstrapNode, "name", bootstrap.name());
            put(bootstrapNode, "descriptor", bootstrap.descriptor());
            bootstrapNode.set("methodHandles", strings(bootstrap.methodHandles()));
        }
        return node;
    }

    private static ObjectNode dependencyNode(Dependency dependency) {
        ObjectNode node = NODES.objectNode();
        node.put("role", dependency.role());
        put(node, "name", dependency.name());
        put(node, "entry", dependency.entry());
        put(node, "groupId", dependency.groupId());
        put(node, "artifactId", dependency.artifactId());
        put(node, "version", dependency.version());
        node.put("coordinatesStatus", dependency.coordinatesStatus().name());
        node.put("coordinatesSource", dependency.coordinatesSource());
        node.put("sha256", dependency.sha256());
        node.put("sizeBytes", dependency.sizeBytes());
        node.put("classesAnalyzed", dependency.classesAnalyzed());
        return node;
    }

    private static ObjectNode packageNode(ExternalPackage pkg) {
        ObjectNode node = NODES.objectNode();
        put(node, "name", pkg.name());
        node.put("referencingClasses", pkg.referencingClasses());
        node.put("jdk", pkg.jdk());
        return node;
    }

    private static ObjectNode findingNode(Finding finding) {
        ObjectNode node = NODES.objectNode();
        node.put("id", finding.id());
        node.put("kind", finding.kind());
        node.put("status", finding.status().name());
        put(node, "subject", finding.subject());
        node.set("value", value(finding.value()));
        ArrayNode evidence = node.putArray("evidence");
        for (Evidence item : finding.evidence()) {
            ObjectNode evidenceNode = evidence.addObject();
            put(evidenceNode, "entry", item.entry());
            put(evidenceNode, "className", item.className());
            put(evidenceNode, "methodName", item.methodName());
            put(evidenceNode, "descriptor", item.descriptor());
            evidenceNode.put("sourceLine", item.sourceLine());
            evidenceNode.put("instructionOrdinal", item.instructionOrdinal());
            evidenceNode.put("source", item.source());
        }
        node.set("limitations", strings(finding.limitations()));
        return node;
    }

    private static ObjectNode diagnosticNode(Diagnostic diagnostic) {
        ObjectNode node = NODES.objectNode();
        node.put("code", diagnostic.code());
        node.put("severity", diagnostic.severity().name());
        put(node, "message", diagnostic.message());
        put(node, "entry", diagnostic.entry());
        return node;
    }

    private static JsonNode value(Object value) {
        if (value == null) {
            return NODES.nullNode();
        }
        if (value instanceof Map<?, ?> map) {
            ObjectNode node = NODES.objectNode();
            map.forEach((key, item) -> node.set(TextSanitizer.wellFormed(String.valueOf(key)), value(item)));
            return node;
        }
        if (value instanceof List<?> list) {
            ArrayNode node = NODES.arrayNode();
            list.forEach(item -> node.add(value(item)));
            return node;
        }
        if (value instanceof Boolean flag) {
            return NODES.booleanNode(flag);
        }
        if (value instanceof Integer number) {
            return NODES.numberNode(number);
        }
        if (value instanceof Long number) {
            return NODES.numberNode(number);
        }
        return NODES.textNode(TextSanitizer.wellFormed(String.valueOf(value)));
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
