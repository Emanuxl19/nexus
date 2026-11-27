package dev.nexus.domain;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Directed graph of call references. An edge records a symbolic reference, not proof of execution. */
public record CallGraph(List<GraphNode> nodes, List<GraphEdge> edges) {

    /** Copies every collection so that the record cannot be changed through the caller's reference. */
    public CallGraph {
        nodes = Collections.unmodifiableList(new ArrayList<>(nodes));
        edges = Collections.unmodifiableList(new ArrayList<>(edges));
    }
}
