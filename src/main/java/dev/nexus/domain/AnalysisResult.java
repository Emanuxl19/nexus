package dev.nexus.domain;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public record AnalysisResult(
        String schemaVersion,
        ArtifactInfo artifact,
        AnalysisOptions options,
        List<ClassInfo> classes,
        List<CallEdge> callEdges,
        List<Dependency> dependencies,
        List<ExternalPackage> externalPackages,
        List<Finding> findings,
        List<Diagnostic> diagnostics,
        List<String> limitations,
        boolean partial) {

    /** Copies every collection so that the record cannot be changed through the caller's reference. */
    public AnalysisResult {
        classes = Collections.unmodifiableList(new ArrayList<>(classes));
        callEdges = Collections.unmodifiableList(new ArrayList<>(callEdges));
        dependencies = Collections.unmodifiableList(new ArrayList<>(dependencies));
        externalPackages = Collections.unmodifiableList(new ArrayList<>(externalPackages));
        findings = Collections.unmodifiableList(new ArrayList<>(findings));
        diagnostics = Collections.unmodifiableList(new ArrayList<>(diagnostics));
        limitations = Collections.unmodifiableList(new ArrayList<>(limitations));
    }

    public static final String SCHEMA_VERSION = "1.1";
}
