package dev.nexus.analysis;

import dev.nexus.domain.CallEdge;
import dev.nexus.domain.CallKind;
import dev.nexus.domain.CallSite;
import dev.nexus.domain.ClassInfo;
import dev.nexus.domain.Resolution;
import dev.nexus.infrastructure.DiagnosticLog;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Classifies invocation instructions. The classification describes the symbolic reference in the class file. When
 * the owner does not declare the method, the supertypes read from the artifact are searched for the declaration
 * the owner inherits; that names a declaration and never states which method runs.
 */
public final class CallReferenceAnalyzer {

    private static final Comparator<CallEdge> ORDER = Comparator
            .comparing((CallEdge e) -> e.site().caller().entry())
            .thenComparing(e -> e.site().caller().className())
            .thenComparing(e -> e.site().caller().name())
            .thenComparing(e -> e.site().caller().descriptor())
            .thenComparingInt(e -> e.site().instructionOrdinal());

    public List<CallEdge> analyze(List<CallSite> sites, ClassIndex index, DiagnosticLog log) {
        TypeHierarchy hierarchy = new TypeHierarchy(index);
        List<CallEdge> edges = new ArrayList<>(sites.size());
        int limited = 0;
        for (CallSite site : sites) {
            CallEdge edge = classify(site, index, hierarchy);
            if (edge == null) {
                limited++;
                edge = unresolved(site, Resolution.NOT_DECLARED_ON_OWNER);
            }
            edges.add(edge);
        }
        if (limited > 0) {
            log.error("HIERARCHY_SEARCH_LIMITED", limited + " call references stayed unresolved because the search"
                    + " stopped after " + TypeHierarchy.MAX_SUPERTYPES + " supertypes of their owner", null);
        }
        edges.sort(ORDER);
        return edges;
    }

    /** Returns null when the supertype search was cut by its limit before finding a declaration. */
    private static CallEdge classify(CallSite site, ClassIndex index, TypeHierarchy hierarchy) {
        if (site.owner() == null) {
            return new CallEdge(site, CallKind.DYNAMIC_SITE, Resolution.NOT_APPLICABLE, null, null);
        }
        CallKind byOpcode = switch (site.opcode()) {
            case "INVOKEVIRTUAL" -> CallKind.VIRTUAL_REFERENCE;
            case "INVOKEINTERFACE" -> CallKind.INTERFACE_REFERENCE;
            default -> CallKind.DIRECT_REFERENCE;
        };
        if (!index.contains(site.owner())) {
            return new CallEdge(site, byOpcode, Resolution.EXTERNAL, null, null);
        }
        ClassInfo owner = index.unique(site.owner());
        if (owner == null) {
            return unresolved(site, Resolution.AMBIGUOUS_OWNER);
        }
        if (owner.declares(site.name(), site.descriptor())) {
            return new CallEdge(site, byOpcode, Resolution.DECLARED_IN_ARTIFACT, owner.name(), owner.entry());
        }
        TypeHierarchy.Lookup lookup = hierarchy.inherited(owner, site.name(), site.descriptor());
        return switch (lookup.outcome()) {
            case FOUND -> new CallEdge(site, byOpcode, Resolution.DECLARED_ON_SUPERTYPE, lookup.declaring().name(),
                    lookup.declaring().entry());
            case AMBIGUOUS -> unresolved(site, Resolution.AMBIGUOUS_SUPERTYPE);
            case NOT_FOUND -> unresolved(site, Resolution.NOT_DECLARED_ON_OWNER);
            case LIMITED -> null;
        };
    }

    private static CallEdge unresolved(CallSite site, Resolution resolution) {
        return new CallEdge(site, CallKind.UNRESOLVED, resolution, null, null);
    }
}
