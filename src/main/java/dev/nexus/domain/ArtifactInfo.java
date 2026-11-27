package dev.nexus.domain;

import java.util.Collections;
import java.util.SortedMap;
import java.util.TreeMap;

/** {@code manifest} is null when the artifact has none (for example a standalone class file). */
public record ArtifactInfo(
        String fileName,
        String sha256,
        long sizeBytes,
        ArtifactLayout layout,
        SortedMap<String, String> manifest,
        boolean multiRelease) {

    /** Copies every collection so that the record cannot be changed through the caller's reference. */
    public ArtifactInfo {
        manifest = manifest == null ? null : Collections.unmodifiableSortedMap(new TreeMap<>(manifest));
    }
}
