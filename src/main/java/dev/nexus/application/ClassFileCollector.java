package dev.nexus.application;

import dev.nexus.archive.ArchiveScan;
import dev.nexus.archive.ArchiveScanner;
import dev.nexus.archive.ClassEntry;
import dev.nexus.archive.LayoutResolver;
import dev.nexus.archive.LayoutResolver.EntryKind;
import dev.nexus.archive.ZipStructure;
import dev.nexus.bytecode.ClassFileParser;
import dev.nexus.bytecode.ClassParseException;
import dev.nexus.bytecode.ParseBudget;
import dev.nexus.domain.AnalysisOptions;
import dev.nexus.domain.ClassOrigin;
import dev.nexus.infrastructure.Deadline;
import dev.nexus.infrastructure.DiagnosticLog;
import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Reads the class files of named top-level classes, with their nested classes, out of an artifact. It goes through
 * the same scanner and limits as the analysis, so a hostile archive is refused in the same way. Versioned entries
 * of a multi-release archive are left out: only the base class is collected.
 */
public final class ClassFileCollector {

    /** {@code files} maps internal names without extension to class file bytes; {@code entry} is the outer class. */
    public record ClassFiles(String className, String entry, Map<String, byte[]> files) {

        public ClassFiles {
            files = Map.copyOf(files);
        }
    }

    private static final class Group {
        private final Map<String, byte[]> files = new TreeMap<>();
        private String entry;
        private boolean ambiguous;
    }

    private static final String CLASS_SUFFIX = ".class";

    private final ArchiveScanner scanner = new ArchiveScanner();
    private final ClassFileParser parser = new ClassFileParser();

    /**
     * @param classNames qualified names of the top-level classes wanted; for a single class file an empty set means
     *                   the class it holds
     */
    public List<ClassFiles> collect(Path file, AnalysisOptions options, Set<String> classNames, DiagnosticLog log) {
        ArtifactAnalyzer.validate(file, options.limits());
        byte[] head = ArtifactAnalyzer.readHead(file);
        String fileName = String.valueOf(file.getFileName());
        Map<String, Group> groups = new TreeMap<>();
        if (ArtifactAnalyzer.isClassFile(head)) {
            collectClassFile(file, fileName, options, classNames, groups);
        } else if (ZipStructure.startsWithLocalHeader(head) || ZipStructure.startsWithEmptyArchive(head)) {
            collectArchive(file, fileName, options, classNames, groups, log);
        } else {
            throw new InputRejectedException(
                    "unrecognized format: the file starts with neither a class file nor a ZIP signature");
        }

        List<ClassFiles> found = new ArrayList<>();
        Set<String> wanted = new TreeSet<>(classNames);
        wanted.addAll(groups.keySet());
        for (String name : wanted) {
            Group group = groups.get(name);
            if (group == null || group.entry == null) {
                log.error("DECOMPILE_CLASS_NOT_FOUND", "class " + name + " was not found among the entries read",
                        null);
            } else if (group.ambiguous) {
                log.error("DECOMPILE_AMBIGUOUS_CLASS", "class " + name + " or one of its nested classes is defined"
                        + " by more than one entry; it is not decompiled", group.entry);
            } else {
                found.add(new ClassFiles(name, group.entry, group.files));
            }
        }
        return found;
    }

    private void collectClassFile(Path file, String fileName, AnalysisOptions options, Set<String> classNames,
            Map<String, Group> groups) {
        byte[] bytes;
        try {
            if (Files.size(file) > options.limits().maxEntryBytes()) {
                throw new InputRejectedException("class file is larger than the per-class limit of "
                        + options.limits().maxEntryBytes() + " bytes");
            }
            bytes = Files.readAllBytes(file);
        } catch (IOException e) {
            throw new InputRejectedException("file could not be read: " + fileName);
        }
        String name;
        try {
            name = parser.parse(bytes, fileName, ClassOrigin.APPLICATION, null, text -> false, new ParseBudget(0, 0))
                    .info().name();
        } catch (ClassParseException e) {
            throw new InputRejectedException("class file could not be parsed: " + e.getMessage());
        }
        if (classNames.isEmpty() || classNames.contains(name)) {
            Group group = groups.computeIfAbsent(name, key -> new Group());
            group.entry = fileName;
            group.files.put(name.replace('.', '/'), bytes);
        }
    }

    private void collectArchive(Path file, String fileName, AnalysisOptions options, Set<String> classNames,
            Map<String, Group> groups, DiagnosticLog log) {
        Deadline deadline = Deadline.startingNow(options.limits().timeBudgetMillis());
        try {
            if (ZipStructure.declaredEntryCount(file) == ZipStructure.NO_END_RECORD) {
                log.error("ARCHIVE_TRUNCATED", "no end-of-central-directory record ends the file; the archive is"
                        + " truncated or malformed and may be missing entries", null);
            }
        } catch (IOException e) {
            throw new InputRejectedException("file could not be read: " + fileName);
        }
        ArchiveScan scan;
        try (InputStream in = new BufferedInputStream(Files.newInputStream(file))) {
            scan = scanner.scan(in, options, deadline, log, entry -> offer(entry, classNames, groups));
        } catch (IOException e) {
            throw new InputRejectedException("file could not be read: " + fileName);
        }
        if (scan.entryCount() == 0 && scan.readFailed()) {
            throw new InputRejectedException("archive is not readable: no entry could be read");
        }
    }

    private static void offer(ClassEntry entry, Set<String> classNames, Map<String, Group> groups) {
        if (entry.kind() == EntryKind.VERSIONED_CLASS) {
            return;
        }
        String path = LayoutResolver.classPathWithinRoot(entry.logicalPath());
        if (!path.endsWith(CLASS_SUFFIX)) {
            return;
        }
        String internalName = path.substring(0, path.length() - CLASS_SUFFIX.length());
        // A dollar sign that starts the simple name belongs to the name; only a later one separates a nested class.
        int nested = internalName.indexOf('$', internalName.lastIndexOf('/') + 2);
        String outer = nested < 0 ? internalName : internalName.substring(0, nested);
        String className = outer.replace('/', '.');
        if (!classNames.contains(className)) {
            return;
        }
        Group group = groups.computeIfAbsent(className, key -> new Group());
        if (group.files.putIfAbsent(internalName, entry.bytes()) != null) {
            group.ambiguous = true;
        }
        if (nested < 0) {
            group.entry = entry.path();
        }
    }
}
