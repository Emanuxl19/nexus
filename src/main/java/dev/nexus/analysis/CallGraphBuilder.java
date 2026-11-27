package dev.nexus.analysis;

import dev.nexus.domain.AnalysisResult;
import dev.nexus.domain.CallEdge;
import dev.nexus.domain.CallGraph;
import dev.nexus.domain.CallSite;
import dev.nexus.domain.ClassInfo;
import dev.nexus.domain.GraphEdge;
import dev.nexus.domain.GraphNode;
import dev.nexus.domain.MethodInfo;
import dev.nexus.domain.Resolution;
import dev.nexus.infrastructure.Hashing;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Builds the directed graph of call references. Node and edge identifiers are hashes of their canonical keys, so
 * they do not depend on the order in which the artifact was scanned.
 */
public final class CallGraphBuilder {

    private static final char SEP = '\u0000';

    public CallGraph build(AnalysisResult result) {
        Map<String, GraphNode> nodes = new TreeMap<>();
        for (ClassInfo info : result.classes()) {
            for (MethodInfo method : info.methods()) {
                declared(nodes, info.entry(), info.name(), method.name(), method.descriptor());
            }
        }
        Map<String, GraphEdge> edges = new TreeMap<>();
        for (CallEdge edge : result.callEdges()) {
            CallSite site = edge.site();
            String callerKey = declaredKey(site.caller().entry(), site.caller().className(), site.caller().name(),
                    site.caller().descriptor());
            String source = declared(nodes, site.caller().entry(), site.caller().className(), site.caller().name(),
                    site.caller().descriptor());
            String target = target(nodes, edge, callerKey);
            String id = "e" + shortHash(callerKey + SEP + site.instructionOrdinal());
            edges.put(id, new GraphEdge(id, source, target, edge.kind(), edge.resolution(), site.opcode(),
                    site.instructionOrdinal(), site.sourceLine()));
        }
        return new CallGraph(List.copyOf(nodes.values()), new ArrayList<>(edges.values()));
    }

    private static String target(Map<String, GraphNode> nodes, CallEdge edge, String callerKey) {
        CallSite site = edge.site();
        if (site.owner() == null) {
            String key = "D" + SEP + callerKey + SEP + site.instructionOrdinal();
            String label = "invokedynamic " + site.name() + site.descriptor() + " via "
                    + site.bootstrap().owner() + "#" + site.bootstrap().name();
            return put(nodes, key, GraphNode.DYNAMIC_SITE, label, null, null);
        }
        if (edge.resolution() == Resolution.DECLARED_IN_ARTIFACT) {
            return declared(nodes, edge.targetEntry(), site.owner(), site.name(), site.descriptor());
        }
        String kind = edge.resolution() == Resolution.EXTERNAL ? GraphNode.EXTERNAL_METHOD
                : GraphNode.UNRESOLVED_METHOD;
        String key = "X" + SEP + site.owner() + SEP + site.name() + SEP + site.descriptor();
        return put(nodes, key, kind, site.owner() + "#" + site.name() + site.descriptor(), site.owner(), null);
    }

    private static String declared(Map<String, GraphNode> nodes, String entry, String className, String name,
            String descriptor) {
        return put(nodes, declaredKey(entry, className, name, descriptor), GraphNode.METHOD,
                className + "#" + name + descriptor, className, entry);
    }

    private static String declaredKey(String entry, String className, String name, String descriptor) {
        return "M" + SEP + entry + SEP + className + SEP + name + SEP + descriptor;
    }

    private static String put(Map<String, GraphNode> nodes, String key, String kind, String label, String className,
            String entry) {
        String id = "n" + shortHash(key);
        nodes.putIfAbsent(id, new GraphNode(id, kind, label, className, entry));
        return id;
    }

    private static String shortHash(String key) {
        return Hashing.sha256Hex(key).substring(0, 24);
    }
}
