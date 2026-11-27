package dev.nexus.archive;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** {@code sha256} and {@code sizeBytes} are null when the nested archive exceeded its size limit and was not read. */
public record NestedLibrary(
        String entry,
        Long sizeBytes,
        String sha256,
        boolean inspected,
        List<PomCoordinates> coordinates,
        int classCount) {

    /** Copies every collection so that the record cannot be changed through the caller's reference. */
    public NestedLibrary {
        coordinates = Collections.unmodifiableList(new ArrayList<>(coordinates));
    }
}
