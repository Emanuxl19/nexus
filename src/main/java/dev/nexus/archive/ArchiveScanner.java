package dev.nexus.archive;

import dev.nexus.archive.LayoutResolver.EntryKind;
import dev.nexus.archive.LayoutResolver.EntryRole;
import dev.nexus.domain.AnalysisLimits;
import dev.nexus.domain.AnalysisOptions;
import dev.nexus.infrastructure.Deadline;
import dev.nexus.infrastructure.DiagnosticLog;
import dev.nexus.infrastructure.Hashing;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Consumer;
import java.util.jar.Manifest;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Streams a JAR once, entirely in memory and without extracting anything to disk. Class bytes are handed to the
 * sink as they are read; everything else is reduced to archive-level facts. Entry names are treated as data.
 */
public final class ArchiveScanner {

    private static final long MAX_METADATA_BYTES = 1024L * 1024L;
    private static final int MAX_ATTRIBUTE_LENGTH = 512;

    public ArchiveScan scan(InputStream input, AnalysisOptions options, Deadline deadline, DiagnosticLog log,
            Consumer<ClassEntry> sink) {
        Scan scan = new Scan(options, deadline, log, sink);
        scan.topLevel(input);
        return scan.result();
    }

    /** Raised after the corresponding diagnostic has been recorded, to unwind out of nested reads. */
    private static final class StopScan extends RuntimeException {

        private static final long serialVersionUID = 1L;

        StopScan() {
            super(null, null, false, false);
        }
    }

    private static final class Scan {

        private final AnalysisLimits limits;
        private final boolean includeLibs;
        private final Deadline deadline;
        private final DiagnosticLog log;
        private final Consumer<ClassEntry> sink;
        private final BoundedReader reader = new BoundedReader(this::account);

        private final List<PomCoordinates> embedded = new ArrayList<>();
        private final List<NestedLibrary> libraries = new ArrayList<>();
        private final Set<String> duplicates = new TreeSet<>();
        private SortedMap<String, String> manifest;
        private boolean boot;
        private boolean war;
        private int entries;
        private int topLevelEntries;
        private long totalBytes;
        private int moduleDescriptors;
        private boolean readFailed;
        private boolean stoppedByLimit;

        Scan(AnalysisOptions options, Deadline deadline, DiagnosticLog log, Consumer<ClassEntry> sink) {
            this.limits = options.limits();
            this.includeLibs = options.includeLibs();
            this.deadline = deadline;
            this.log = log;
            this.sink = sink;
        }

        ArchiveScan result() {
            if (moduleDescriptors > 0) {
                log.info("MODULE_DESCRIPTOR_NOT_ANALYZED",
                        moduleDescriptors + " module-info.class entries were found; module descriptors are not"
                                + " analyzed", null);
            }
            return new ArchiveScan(boot, war, manifest, List.copyOf(embedded), List.copyOf(libraries),
                    duplicates, entries, topLevelEntries, readFailed, stoppedByLimit);
        }

        void topLevel(InputStream input) {
            Set<String> seen = new HashSet<>();
            try (ZipInputStream zip = new ZipInputStream(input)) {
                while (true) {
                    checkDeadline();
                    ZipEntry entry = zip.getNextEntry();
                    if (entry == null) {
                        break;
                    }
                    if (topLevelEntries >= limits.maxEntries()) {
                        log.error("LIMIT_ENTRIES",
                                "archive has more than " + limits.maxEntries() + " entries; reading stopped", null);
                        throw new StopScan();
                    }
                    entries++;
                    topLevelEntries++;
                    topLevelEntry(zip, entry.getName(), seen);
                }
            } catch (StopScan stop) {
                stoppedByLimit = true;
            } catch (IOException | IllegalArgumentException e) {
                readFailed = true;
                log.error("ARCHIVE_READ_FAILED",
                        "archive could not be read to its end (" + describe(e) + "); entries after the failure"
                                + " were not inspected", null);
            }
        }

        private void topLevelEntry(ZipInputStream zip, String name, Set<String> seen) throws IOException {
            if (!seen.add(name)) {
                if (duplicates.add(name)) {
                    log.error("DUPLICATE_ENTRY", "entry appears more than once; no copy of it is used", name);
                    // The first copy was already consumed: withdraw whatever it contributed.
                    if (name.equals(LayoutResolver.MANIFEST)) {
                        manifest = null;
                    }
                    embedded.removeIf(pom -> pom.entry().equals(name));
                    libraries.removeIf(library -> library.entry().equals(name));
                }
                reader.drain(zip);
                return;
            }
            String unsafe = EntryNames.unsafeReason(name);
            if (unsafe != null) {
                log.error("UNSAFE_ENTRY_NAME", unsafe + "; entry skipped", name);
                reader.drain(zip);
                return;
            }
            if (name.endsWith("/")) {
                // A directory entry may still carry content; it has to be read here so that it is accounted.
                reader.drain(zip);
                return;
            }
            if (name.startsWith(LayoutResolver.BOOT_PREFIX)) {
                boot = true;
            }
            if (name.startsWith(LayoutResolver.WAR_PREFIX)) {
                war = true;
            }
            EntryRole role = LayoutResolver.classify(name);
            switch (role.kind()) {
                case MANIFEST -> readManifest(zip, name);
                case POM_PROPERTIES -> {
                    PomCoordinates coordinates = readPom(zip, name);
                    if (coordinates != null) {
                        embedded.add(coordinates);
                    }
                }
                case NESTED_JAR -> nestedJar(zip, name);
                case ROOT_CLASS, APP_CLASS, VERSIONED_CLASS ->
                        deliverClass(zip, name, role.logicalPath(), role.kind(), role.release());
                case MODULE_DESCRIPTOR -> {
                    moduleDescriptors++;
                    reader.drain(zip);
                }
                default -> reader.drain(zip);
            }
        }

        private void deliverClass(InputStream in, String path, String logicalPath, EntryKind kind, Integer release)
                throws IOException {
            byte[] bytes = reader.read(in, limits.maxEntryBytes());
            if (bytes == null) {
                log.error("ENTRY_TOO_LARGE",
                        "class entry is larger than " + limits.maxEntryBytes() + " bytes; entry skipped", path);
                return;
            }
            sink.accept(new ClassEntry(path, logicalPath, kind, release, bytes));
        }

        private void nestedJar(ZipInputStream zip, String name) throws IOException {
            byte[] bytes = reader.read(zip, limits.maxNestedJarBytes());
            if (bytes == null) {
                log.error("ENTRY_TOO_LARGE",
                        "nested archive is larger than " + limits.maxNestedJarBytes() + " bytes; not inspected",
                        name);
                libraries.add(new NestedLibrary(name, null, null, false, List.of(), 0));
                return;
            }
            long size = bytes.length;
            String sha256 = Hashing.sha256Hex(bytes);
            if (limits.maxNestedDepth() < 1) {
                log.error("NESTED_DEPTH_EXCEEDED", "nested archive was not opened (maximum nested depth is 0)",
                        name);
                libraries.add(new NestedLibrary(name, size, sha256, false, List.of(), 0));
                return;
            }
            if (!ZipStructure.startsWithLocalHeader(bytes) && !ZipStructure.startsWithEmptyArchive(bytes)) {
                log.error("NESTED_ARCHIVE_UNREADABLE", "nested entry does not start with a ZIP signature", name);
                libraries.add(new NestedLibrary(name, size, sha256, false, List.of(), 0));
                return;
            }
            List<PomCoordinates> coordinates = new ArrayList<>();
            int[] classCount = new int[1];
            try {
                scanNested(name, bytes, coordinates, classCount);
            } finally {
                libraries.add(new NestedLibrary(name, size, sha256, true, List.copyOf(coordinates), classCount[0]));
            }
        }

        private void scanNested(String outer, byte[] bytes, List<PomCoordinates> coordinates, int[] classCount) {
            Set<String> seen = new HashSet<>();
            int deeperArchives = 0;
            int innerEntries = 0;
            boolean complete = false;
            try (ZipInputStream inner = new ZipInputStream(new ByteArrayInputStream(bytes))) {
                while (true) {
                    checkDeadline();
                    ZipEntry entry = inner.getNextEntry();
                    if (entry == null) {
                        complete = true;
                        break;
                    }
                    if (innerEntries >= limits.maxEntries()) {
                        // The limit is per archive: only this library is cut, the outer scan goes on.
                        log.error("LIMIT_ENTRIES",
                                "nested archive has more than " + limits.maxEntries() + " entries; the rest of it"
                                        + " was not read", outer);
                        break;
                    }
                    entries++;
                    innerEntries++;
                    String name = entry.getName();
                    String path = outer + "!/" + name;
                    if (!seen.add(name)) {
                        if (duplicates.add(path)) {
                            log.error("DUPLICATE_ENTRY", "entry appears more than once; no copy of it is used",
                                    path);
                        }
                        reader.drain(inner);
                        continue;
                    }
                    String unsafe = EntryNames.unsafeReason(name);
                    if (unsafe != null) {
                        log.error("UNSAFE_ENTRY_NAME", unsafe + "; entry skipped", path);
                        reader.drain(inner);
                        continue;
                    }
                    if (name.endsWith("/")) {
                        reader.drain(inner);
                        continue;
                    }
                    EntryRole role = LayoutResolver.classify(name);
                    switch (role.kind()) {
                        case POM_PROPERTIES -> {
                            PomCoordinates pom = readPom(inner, path);
                            if (pom != null) {
                                coordinates.add(pom);
                            }
                        }
                        case NESTED_JAR -> {
                            deeperArchives++;
                            reader.drain(inner);
                        }
                        case ROOT_CLASS -> {
                            classCount[0]++;
                            if (includeLibs) {
                                deliverClass(inner, path, name, EntryKind.LIBRARY_CLASS, null);
                            } else {
                                reader.drain(inner);
                            }
                        }
                        default -> reader.drain(inner);
                    }
                }
            } catch (IOException | IllegalArgumentException e) {
                log.error("NESTED_ARCHIVE_UNREADABLE",
                        "nested archive could not be read to its end (" + describe(e) + ")", outer);
            }
            if (complete) {
                int declared = ZipStructure.declaredEntryCount(bytes, bytes.length);
                if (declared == ZipStructure.COUNT_UNKNOWN) {
                    log.error("ARCHIVE_ENTRY_COUNT_UNVERIFIED",
                            "nested archive defers its entry count to a ZIP64 record, which is not read; the "
                                    + innerEntries + " entries that could be read were not checked against it",
                            outer);
                } else if (declared == ZipStructure.NO_END_RECORD || declared != innerEntries) {
                    log.error("NESTED_ARCHIVE_INCONSISTENT",
                            "nested archive is truncated or its central directory does not match the "
                                    + innerEntries + " entries that could be read", outer);
                }
            }
            if (deeperArchives > 0) {
                log.error("NESTED_DEPTH_EXCEEDED",
                        deeperArchives + " archives nested inside this library were not opened (maximum nested"
                                + " depth is " + limits.maxNestedDepth() + ")", outer);
            }
        }

        private void readManifest(InputStream in, String name) throws IOException {
            byte[] bytes = reader.read(in, Math.min(limits.maxEntryBytes(), MAX_METADATA_BYTES));
            if (bytes == null) {
                log.error("ENTRY_TOO_LARGE", "manifest exceeds the metadata size limit; not read", name);
                return;
            }
            try {
                Manifest parsed = new Manifest(new ByteArrayInputStream(bytes));
                SortedMap<String, String> attributes = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
                parsed.getMainAttributes().forEach((key, value) ->
                        attributes.put(key.toString(), truncate(String.valueOf(value))));
                manifest = attributes;
            } catch (IOException | IllegalArgumentException e) {
                log.error("MANIFEST_UNREADABLE", "manifest could not be parsed (" + describe(e) + ")", name);
            }
        }

        private PomCoordinates readPom(InputStream in, String path) throws IOException {
            byte[] bytes = reader.read(in, Math.min(limits.maxEntryBytes(), MAX_METADATA_BYTES));
            if (bytes == null) {
                log.error("ENTRY_TOO_LARGE", "pom.properties exceeds the metadata size limit; not read", path);
                return null;
            }
            Properties properties = new Properties();
            try {
                properties.load(new ByteArrayInputStream(bytes));
            } catch (IOException | IllegalArgumentException e) {
                log.warning("POM_PROPERTIES_UNREADABLE", "pom.properties could not be parsed", path);
                return null;
            }
            return new PomCoordinates(path, property(properties, "groupId"), property(properties, "artifactId"),
                    property(properties, "version"));
        }

        private static String property(Properties properties, String key) {
            String value = properties.getProperty(key);
            if (value == null || value.isBlank()) {
                return null;
            }
            return truncate(value.trim());
        }

        private static String truncate(String value) {
            return value.length() <= MAX_ATTRIBUTE_LENGTH ? value : value.substring(0, MAX_ATTRIBUTE_LENGTH) + "...";
        }

        private void account(long bytes) {
            totalBytes += bytes;
            if (totalBytes > limits.maxTotalBytes()) {
                log.error("LIMIT_TOTAL_BYTES",
                        "cumulative uncompressed size exceeded " + limits.maxTotalBytes() + " bytes; reading"
                                + " stopped", null);
                throw new StopScan();
            }
        }

        private void checkDeadline() {
            if (deadline.expired()) {
                log.error("TIME_BUDGET_EXCEEDED",
                        "time budget of " + limits.timeBudgetMillis() + " ms was used up; reading stopped", null);
                throw new StopScan();
            }
        }

        private static String describe(Exception e) {
            return e.getClass().getSimpleName();
        }
    }
}
