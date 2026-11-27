package dev.nexus.archive;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.Set;

/**
 * Archive-level facts collected while streaming a JAR. {@code manifest} compares attribute names without regard to
 * case, as the JAR specification does. {@code topLevelEntryCount} counts entries streamed from the outer archive;
 * {@code entryCount} also includes those of nested libraries. {@code readFailed} means the stream broke before its
 * end; {@code stoppedByLimit} means a configured limit ended the scan early.
 */
public record ArchiveScan(
        boolean bootLayout,
        boolean warLayout,
        SortedMap<String, String> manifest,
        List<PomCoordinates> embeddedCoordinates,
        List<NestedLibrary> libraries,
        Set<String> duplicateEntries,
        int entryCount,
        int topLevelEntryCount,
        boolean readFailed,
        boolean stoppedByLimit) {

    /** Copies every collection so that the record cannot be changed through the caller's reference. */
    public ArchiveScan {
        manifest = manifest == null ? null : Collections.unmodifiableSortedMap(new TreeMap<>(manifest));
        embeddedCoordinates = Collections.unmodifiableList(new ArrayList<>(embeddedCoordinates));
        libraries = Collections.unmodifiableList(new ArrayList<>(libraries));
        duplicateEntries = Collections.unmodifiableSet(new LinkedHashSet<>(duplicateEntries));
    }
}
