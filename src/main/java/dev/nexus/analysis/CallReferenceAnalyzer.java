package dev.nexus.analysis;

import dev.nexus.domain.CallEdge;
import dev.nexus.domain.CallKind;
import dev.nexus.domain.CallSite;
import dev.nexus.domain.ClassInfo;
import dev.nexus.domain.Resolution;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Classifies invocation instructions. The classification describes the symbolic reference in the class file; it
 * does not walk the type hierarchy and never states which method runs.
 */
public final class CallReferenceAnalyzer {

    private static final Comparator<CallEdge> ORDER = Comparator
            .comparing((CallEdge e) -> e.site().caller().entry())
            .thenComparing(e -> e.site().caller().className())
            .thenComparing(e -> e.site().caller().name())
            .thenComparing(e -> e.site().caller().descriptor())
            .thenComparingInt(e -> e.site().instructionOrdinal());

    public List<CallEdge> analyze(List<CallSite> sites, ClassIndex index) {
        List<CallEdge> edges = new ArrayList<>(sites.size());
        for (CallSite site : sites) {
            edges.add(classify(site, index));
        }
        edges.sort(ORDER);
        return edges;
    }

    private static CallEdge classify(CallSite site, ClassIndex index) {
        if (site.owner() == null) {
            return new CallEdge(site, CallKind.DYNAMIC_SITE, Resolution.NOT_APPLICABLE, null);
        }
        CallKind byOpcode = switch (site.opcode()) {
            case "INVOKEVIRTUAL" -> CallKind.VIRTUAL_REFERENCE;
            case "INVOKEINTERFACE" -> CallKind.INTERFACE_REFERENCE;
            default -> CallKind.DIRECT_REFERENCE;
        };
        if (!index.contains(site.owner())) {
            return new CallEdge(site, byOpcode, Resolution.EXTERNAL, null);
        }
        ClassInfo owner = index.unique(site.owner());
        if (owner == null) {
            return new CallEdge(site, CallKind.UNRESOLVED, Resolution.AMBIGUOUS_OWNER, null);
        }
        if (!owner.declares(site.name(), site.descriptor())) {
            return new CallEdge(site, CallKind.UNRESOLVED, Resolution.NOT_DECLARED_ON_OWNER, null);
        }
        return new CallEdge(site, byOpcode, Resolution.DECLARED_IN_ARTIFACT, owner.entry());
    }
}
