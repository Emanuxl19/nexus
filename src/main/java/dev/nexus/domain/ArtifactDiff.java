package dev.nexus.domain;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * What differs between two analysed artifacts. It compares what each analysis reported, so it is only as complete
 * as those analyses: {@code oldPartial} and {@code newPartial} say whether either one was cut short.
 */
public record ArtifactDiff(
        String schemaVersion,
        ArtifactInfo oldArtifact,
        ArtifactInfo newArtifact,
        AnalysisOptions options,
        boolean oldPartial,
        boolean newPartial,
        List<String> addedClasses,
        List<String> removedClasses,
        List<ClassChange> changedClasses,
        List<String> ambiguousClasses,
        int unchangedClasses,
        List<EndpointChange> endpointChanges,
        List<DependencyChange> dependencyChanges,
        List<String> limitations) {

    public static final String SCHEMA_VERSION = "1.0";

    /** Copies every collection so that the record cannot be changed through the caller's reference. */
    public ArtifactDiff {
        addedClasses = Collections.unmodifiableList(new ArrayList<>(addedClasses));
        removedClasses = Collections.unmodifiableList(new ArrayList<>(removedClasses));
        changedClasses = Collections.unmodifiableList(new ArrayList<>(changedClasses));
        ambiguousClasses = Collections.unmodifiableList(new ArrayList<>(ambiguousClasses));
        endpointChanges = Collections.unmodifiableList(new ArrayList<>(endpointChanges));
        dependencyChanges = Collections.unmodifiableList(new ArrayList<>(dependencyChanges));
        limitations = Collections.unmodifiableList(new ArrayList<>(limitations));
    }

    /** True when the two analyses reported nothing different. */
    public boolean identical() {
        return addedClasses.isEmpty() && removedClasses.isEmpty() && changedClasses.isEmpty()
                && endpointChanges.isEmpty() && dependencyChanges.isEmpty();
    }
}
