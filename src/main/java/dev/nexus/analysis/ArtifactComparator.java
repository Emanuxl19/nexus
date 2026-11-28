package dev.nexus.analysis;

import dev.nexus.domain.AnalysisResult;
import dev.nexus.domain.ArtifactDiff;
import dev.nexus.domain.ClassChange;
import dev.nexus.domain.ClassInfo;
import dev.nexus.domain.Dependency;
import dev.nexus.domain.DependencyChange;
import dev.nexus.domain.EndpointChange;
import dev.nexus.domain.FieldInfo;
import dev.nexus.domain.Finding;
import dev.nexus.domain.MemberChange;
import dev.nexus.domain.MethodInfo;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Compares two analysis results. Classes are matched by name, members by name and descriptor, endpoints by HTTP
 * method, path and handler, dependencies by role and coordinates. Nothing is read from the artifacts here; a
 * difference the analyses do not record, such as a changed method body of the same length, is not found.
 */
public final class ArtifactComparator {

    static final List<String> LIMITATIONS = List.of(
            "Only what both analyses reported is compared; a partial analysis hides differences.",
            "Method bodies are compared by instruction count only; a change that keeps the count is not reported.",
            "Classes are matched by name; a class defined more than once in either artifact is not compared.",
            "A renamed class or member appears as one removal and one addition.",
            "Compiler-generated members, such as lambda bodies, may be renamed by an unrelated change.");

    public ArtifactDiff compare(AnalysisResult oldResult, AnalysisResult newResult) {
        Map<String, List<ClassInfo>> oldClasses = byName(oldResult.classes());
        Map<String, List<ClassInfo>> newClasses = byName(newResult.classes());

        List<String> added = new ArrayList<>();
        List<String> removed = new ArrayList<>();
        List<String> ambiguous = new ArrayList<>();
        List<ClassChange> changed = new ArrayList<>();
        int unchanged = 0;
        Set<String> names = new TreeSet<>(oldClasses.keySet());
        names.addAll(newClasses.keySet());
        for (String name : names) {
            List<ClassInfo> before = oldClasses.get(name);
            List<ClassInfo> after = newClasses.get(name);
            if (before == null) {
                added.add(name);
            } else if (after == null) {
                removed.add(name);
            } else if (before.size() > 1 || after.size() > 1) {
                ambiguous.add(name);
            } else {
                List<MemberChange> changes = classChanges(before.get(0), after.get(0));
                if (changes.isEmpty()) {
                    unchanged++;
                } else {
                    changed.add(new ClassChange(name, changes));
                }
            }
        }

        return new ArtifactDiff(ArtifactDiff.SCHEMA_VERSION, oldResult.artifact(), newResult.artifact(),
                newResult.options(), oldResult.partial(), newResult.partial(), added, removed, changed, ambiguous,
                unchanged, endpointChanges(oldResult.findings(), newResult.findings()),
                dependencyChanges(oldResult.dependencies(), newResult.dependencies()), LIMITATIONS);
    }

    private static Map<String, List<ClassInfo>> byName(List<ClassInfo> classes) {
        Map<String, List<ClassInfo>> byName = new TreeMap<>();
        for (ClassInfo info : classes) {
            byName.computeIfAbsent(info.name(), key -> new ArrayList<>()).add(info);
        }
        return byName;
    }

    private static List<MemberChange> classChanges(ClassInfo before, ClassInfo after) {
        List<MemberChange> changes = new ArrayList<>();
        String oldVersion = before.majorVersion() + "." + before.minorVersion();
        String newVersion = after.majorVersion() + "." + after.minorVersion();
        if (!oldVersion.equals(newVersion)) {
            changes.add(changed(MemberChange.CLASS_FILE_VERSION, null, oldVersion, newVersion));
        }
        if (!before.modifiers().equals(after.modifiers())) {
            changes.add(changed(MemberChange.CLASS_MODIFIERS, null, before.modifiers(), after.modifiers()));
        }
        if (!Objects.equals(before.superName(), after.superName())) {
            changes.add(changed(MemberChange.SUPERCLASS, null, before.superName(), after.superName()));
        }
        Set<String> oldInterfaces = new TreeSet<>(before.interfaces());
        Set<String> newInterfaces = new TreeSet<>(after.interfaces());
        for (String name : union(oldInterfaces, newInterfaces)) {
            if (!oldInterfaces.contains(name)) {
                changes.add(new MemberChange(MemberChange.ADDED, MemberChange.INTERFACE, name, null));
            } else if (!newInterfaces.contains(name)) {
                changes.add(new MemberChange(MemberChange.REMOVED, MemberChange.INTERFACE, name, null));
            }
        }

        Map<String, FieldInfo> oldFields = new TreeMap<>();
        before.fields().forEach(field -> oldFields.putIfAbsent(field.name() + ":" + field.descriptor(), field));
        Map<String, FieldInfo> newFields = new TreeMap<>();
        after.fields().forEach(field -> newFields.putIfAbsent(field.name() + ":" + field.descriptor(), field));
        for (String key : union(oldFields.keySet(), newFields.keySet())) {
            FieldInfo oldField = oldFields.get(key);
            FieldInfo newField = newFields.get(key);
            if (oldField == null) {
                changes.add(new MemberChange(MemberChange.ADDED, MemberChange.FIELD, key, null));
            } else if (newField == null) {
                changes.add(new MemberChange(MemberChange.REMOVED, MemberChange.FIELD, key, null));
            } else if (!oldField.modifiers().equals(newField.modifiers())) {
                changes.add(changed(MemberChange.FIELD, key, "modifiers " + oldField.modifiers(),
                        newField.modifiers()));
            }
        }

        Map<String, MethodInfo> oldMethods = new TreeMap<>();
        before.methods().forEach(method -> oldMethods.putIfAbsent(method.name() + method.descriptor(), method));
        Map<String, MethodInfo> newMethods = new TreeMap<>();
        after.methods().forEach(method -> newMethods.putIfAbsent(method.name() + method.descriptor(), method));
        for (String key : union(oldMethods.keySet(), newMethods.keySet())) {
            MethodInfo oldMethod = oldMethods.get(key);
            MethodInfo newMethod = newMethods.get(key);
            if (oldMethod == null) {
                changes.add(new MemberChange(MemberChange.ADDED, MemberChange.METHOD, key, null));
            } else if (newMethod == null) {
                changes.add(new MemberChange(MemberChange.REMOVED, MemberChange.METHOD, key, null));
            } else {
                if (!oldMethod.modifiers().equals(newMethod.modifiers())) {
                    changes.add(changed(MemberChange.METHOD, key, "modifiers " + oldMethod.modifiers(),
                            newMethod.modifiers()));
                }
                if (oldMethod.instructionCount() != newMethod.instructionCount()) {
                    changes.add(changed(MemberChange.METHOD, key,
                            "instruction count " + oldMethod.instructionCount(), newMethod.instructionCount()));
                }
            }
        }
        return changes;
    }

    private static MemberChange changed(String member, String signature, Object before, Object after) {
        return new MemberChange(MemberChange.CHANGED, member, signature, before + " -> " + after);
    }

    private static Set<String> union(Set<String> first, Set<String> second) {
        Set<String> all = new TreeSet<>(first);
        all.addAll(second);
        return all;
    }

    private static List<EndpointChange> endpointChanges(List<Finding> before, List<Finding> after) {
        Map<String, EndpointChange> oldEndpoints = endpoints(before, MemberChange.REMOVED);
        Map<String, EndpointChange> newEndpoints = endpoints(after, MemberChange.ADDED);
        List<EndpointChange> changes = new ArrayList<>();
        for (String key : union(oldEndpoints.keySet(), newEndpoints.keySet())) {
            if (!newEndpoints.containsKey(key)) {
                changes.add(oldEndpoints.get(key));
            } else if (!oldEndpoints.containsKey(key)) {
                changes.add(newEndpoints.get(key));
            }
        }
        return changes;
    }

    /** Keyed by path, then HTTP method, then handler, which is the order the changes are reported in. */
    private static Map<String, EndpointChange> endpoints(List<Finding> findings, String change) {
        Map<String, EndpointChange> endpoints = new TreeMap<>();
        for (Finding finding : findings) {
            if (finding.kind().equals(Finding.DECLARED_ENDPOINT)) {
                String method = String.valueOf(finding.value().get("httpMethod"));
                String path = String.valueOf(finding.value().get("path"));
                endpoints.put(path + '\u0000' + method + '\u0000' + finding.subject(),
                        new EndpointChange(change, method, path, finding.subject()));
            }
        }
        return endpoints;
    }

    private static List<DependencyChange> dependencyChanges(List<Dependency> before, List<Dependency> after) {
        Map<String, Dependency> oldDependencies = dependencies(before);
        Map<String, Dependency> newDependencies = dependencies(after);
        List<DependencyChange> changes = new ArrayList<>();
        for (String key : union(oldDependencies.keySet(), newDependencies.keySet())) {
            Dependency oldDependency = oldDependencies.get(key);
            Dependency newDependency = newDependencies.get(key);
            Dependency any = oldDependency != null ? oldDependency : newDependency;
            String change = null;
            if (oldDependency == null) {
                change = DependencyChange.ADDED;
            } else if (newDependency == null) {
                change = DependencyChange.REMOVED;
            } else if (!Objects.equals(oldDependency.version(), newDependency.version())) {
                change = DependencyChange.VERSION_CHANGED;
            } else if (oldDependency.sha256() != null && newDependency.sha256() != null
                    && !oldDependency.sha256().equals(newDependency.sha256())) {
                change = DependencyChange.CONTENT_CHANGED;
            }
            if (change != null) {
                changes.add(new DependencyChange(change, any.role(), coordinates(any),
                        oldDependency == null ? null : oldDependency.version(),
                        newDependency == null ? null : newDependency.version()));
            }
        }
        return changes;
    }

    private static Map<String, Dependency> dependencies(List<Dependency> dependencies) {
        Map<String, Dependency> byKey = new TreeMap<>();
        for (Dependency dependency : dependencies) {
            byKey.putIfAbsent(dependency.role() + '\u0000' + coordinates(dependency), dependency);
        }
        return byKey;
    }

    private static String coordinates(Dependency dependency) {
        if (dependency.artifactId() == null) {
            return dependency.name();
        }
        return dependency.groupId() == null ? dependency.artifactId()
                : dependency.groupId() + ":" + dependency.artifactId();
    }
}
