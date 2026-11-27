package dev.nexus.analysis;

import dev.nexus.archive.ArchiveScan;
import dev.nexus.archive.EntryNames;
import dev.nexus.archive.LayoutResolver;
import dev.nexus.archive.NestedLibrary;
import dev.nexus.archive.PomCoordinates;
import dev.nexus.domain.ClassInfo;
import dev.nexus.domain.Dependency;
import dev.nexus.domain.EvidenceStatus;
import dev.nexus.domain.ExternalPackage;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Inventories dependency indications. Coordinates are taken as declared from pom.properties; a file name only
 * yields an inference when it splits unambiguously into artifact and version. No vulnerability data is attached.
 */
public final class DependencyAnalyzer {

    private static final Comparator<Dependency> ORDER = Comparator
            .comparing(Dependency::role)
            .thenComparing(d -> d.entry() == null ? "" : d.entry())
            .thenComparing(d -> d.name() == null ? "" : d.name());

    public List<Dependency> dependencies(ArchiveScan scan, boolean includeLibs) {
        List<Dependency> result = new ArrayList<>();
        for (NestedLibrary library : scan.libraries()) {
            result.add(nested(library, includeLibs));
        }
        for (PomCoordinates pom : scan.embeddedCoordinates()) {
            boolean complete = pom.complete();
            result.add(new Dependency(Dependency.EMBEDDED_COORDINATES, pom.artifactId(), pom.entry(),
                    pom.groupId(), pom.artifactId(), pom.version(),
                    complete ? EvidenceStatus.OBSERVED : EvidenceStatus.UNKNOWN,
                    complete ? "POM_PROPERTIES" : "INCOMPLETE_POM_PROPERTIES", null, null, false));
        }
        if (scan.manifest() != null) {
            String classPath = scan.manifest().get("Class-Path");
            if (classPath != null) {
                for (String token : new TreeSet<>(List.of(classPath.trim().split("\\s+")))) {
                    if (!token.isEmpty()) {
                        result.add(fromFileName(Dependency.MANIFEST_CLASS_PATH, token, LayoutResolver.MANIFEST,
                                null, null, false));
                    }
                }
            }
        }
        result.sort(ORDER);
        return List.copyOf(result);
    }

    public List<ExternalPackage> externalPackages(List<ClassInfo> classes, ClassIndex index) {
        Map<String, Set<String>> referencing = new TreeMap<>();
        for (ClassInfo info : classes) {
            for (String type : info.referencedTypes()) {
                if (index.contains(type)) {
                    continue;
                }
                int dot = type.lastIndexOf('.');
                String packageName = dot < 0 ? "" : type.substring(0, dot);
                referencing.computeIfAbsent(packageName, key -> new TreeSet<>()).add(info.name());
            }
        }
        List<ExternalPackage> result = new ArrayList<>();
        referencing.forEach((name, users) ->
                result.add(new ExternalPackage(name, users.size(), name.startsWith("java.") || name.startsWith("jdk."))));
        return List.copyOf(result);
    }

    private static Dependency nested(NestedLibrary library, boolean includeLibs) {
        String fileName = EntryNames.fileName(library.entry());
        boolean analyzed = includeLibs && library.inspected();
        List<PomCoordinates> complete = library.coordinates().stream().filter(PomCoordinates::complete).toList();
        if (complete.size() == 1) {
            PomCoordinates pom = complete.get(0);
            return new Dependency(Dependency.NESTED_LIBRARY, fileName, library.entry(), pom.groupId(),
                    pom.artifactId(), pom.version(), EvidenceStatus.OBSERVED, "POM_PROPERTIES", library.sha256(),
                    library.sizeBytes(), analyzed);
        }
        return fromFileName(Dependency.NESTED_LIBRARY, fileName, library.entry(), library.sha256(),
                library.sizeBytes(), analyzed);
    }

    private static Dependency fromFileName(String role, String reference, String entry, String sha256, Long size,
            boolean analyzed) {
        String[] inferred = FileNameCoordinates.infer(EntryNames.fileName(reference));
        if (inferred == null) {
            return new Dependency(role, reference, entry, null, null, null, EvidenceStatus.UNKNOWN, "NONE", sha256,
                    size, analyzed);
        }
        return new Dependency(role, reference, entry, null, inferred[0], inferred[1], EvidenceStatus.INFERRED,
                "FILE_NAME", sha256, size, analyzed);
    }
}
