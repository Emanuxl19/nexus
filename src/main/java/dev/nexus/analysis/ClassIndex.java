package dev.nexus.analysis;

import dev.nexus.domain.ClassInfo;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Lookup of analyzed classes by name. A name defined more than once is ambiguous and never resolved to one. */
public final class ClassIndex {

    private final Map<String, List<ClassInfo>> byName = new HashMap<>();

    public ClassIndex(List<ClassInfo> classes) {
        for (ClassInfo info : classes) {
            byName.computeIfAbsent(info.name(), key -> new ArrayList<>()).add(info);
        }
    }

    public boolean contains(String className) {
        return byName.containsKey(className);
    }

    public boolean ambiguous(String className) {
        List<ClassInfo> found = byName.get(className);
        return found != null && found.size() > 1;
    }

    /** Returns the class only when exactly one definition exists. */
    public ClassInfo unique(String className) {
        List<ClassInfo> found = byName.get(className);
        return found != null && found.size() == 1 ? found.get(0) : null;
    }
}
