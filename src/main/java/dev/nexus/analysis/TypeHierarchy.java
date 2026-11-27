package dev.nexus.analysis;

import dev.nexus.domain.ClassInfo;
import dev.nexus.domain.MethodInfo;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Finds the supertype, among the classes read from the artifact, that declares a method the symbolic owner inherits.
 * The search follows the order of JVM method resolution (superclasses first, then superinterfaces) but answers only
 * when the artifact alone is enough to be sure: a superclass outside the artifact may declare the method, so the
 * search stops there without a target. The answer names a declaration, never the method that runs.
 */
final class TypeHierarchy {

    /** Supertypes examined per owner; class files are untrusted and may declare arbitrarily deep hierarchies. */
    static final int MAX_SUPERTYPES = 256;

    private static final String OBJECT = "java.lang.Object";
    private static final int ACC_PUBLIC = 0x0001;
    private static final int ACC_PRIVATE = 0x0002;
    private static final int ACC_PROTECTED = 0x0004;
    private static final int ACC_STATIC = 0x0008;
    private static final int ACC_INTERFACE = 0x0200;

    /** Resolution finds these on java.lang.Object before it looks at any superinterface. */
    private static final Set<String> OBJECT_METHODS = Set.of("equals(Ljava/lang/Object;)Z", "hashCode()I",
            "toString()Ljava/lang/String;", "getClass()Ljava/lang/Class;", "clone()Ljava/lang/Object;",
            "finalize()V", "notify()V", "notifyAll()V", "wait()V", "wait(J)V", "wait(JI)V");

    enum Outcome {
        FOUND,
        NOT_FOUND,
        AMBIGUOUS,
        /** Not found, and the search was cut at {@link #MAX_SUPERTYPES}. */
        LIMITED
    }

    record Lookup(Outcome outcome, ClassInfo declaring) {
    }

    private record Supertypes(List<ClassInfo> superclasses, List<ClassInfo> interfaces, boolean reachesObject,
            boolean ambiguous, boolean limited) {
    }

    private static final Lookup NOT_FOUND = new Lookup(Outcome.NOT_FOUND, null);
    private static final Lookup AMBIGUOUS = new Lookup(Outcome.AMBIGUOUS, null);
    private static final Lookup LIMITED = new Lookup(Outcome.LIMITED, null);

    private final ClassIndex index;
    private final Map<ClassInfo, Supertypes> supertypes = new IdentityHashMap<>();
    private final Map<ClassInfo, Map<String, MethodInfo>> methods = new IdentityHashMap<>();

    TypeHierarchy(ClassIndex index) {
        this.index = index;
    }

    /** Looks for an inherited declaration; the caller has already established that the owner declares none. */
    Lookup inherited(ClassInfo owner, String name, String descriptor) {
        if (name.startsWith("<")) {
            return NOT_FOUND;
        }
        String key = name + descriptor;
        Supertypes found = supertypes.computeIfAbsent(owner, this::collect);
        for (ClassInfo superclass : found.superclasses()) {
            if (inherits(owner, superclass, key, false)) {
                return new Lookup(Outcome.FOUND, superclass);
            }
        }
        if (found.ambiguous()) {
            return AMBIGUOUS;
        }
        Lookup miss = found.limited() ? LIMITED : NOT_FOUND;
        if (!found.reachesObject() || OBJECT_METHODS.contains(key)) {
            return miss;
        }
        List<ClassInfo> candidates = new ArrayList<>();
        for (ClassInfo candidate : found.interfaces()) {
            if (inherits(owner, candidate, key, true)) {
                candidates.add(candidate);
            }
        }
        if (candidates.isEmpty()) {
            return miss;
        }
        List<ClassInfo> mostSpecific = new ArrayList<>();
        for (ClassInfo candidate : candidates) {
            if (!overriddenByAnother(candidate, candidates)) {
                mostSpecific.add(candidate);
            }
        }
        return mostSpecific.size() == 1 ? new Lookup(Outcome.FOUND, mostSpecific.get(0)) : AMBIGUOUS;
    }

    private boolean overriddenByAnother(ClassInfo candidate, List<ClassInfo> candidates) {
        for (ClassInfo other : candidates) {
            if (other != candidate && supertypes.computeIfAbsent(other, this::collect).interfaces()
                    .contains(candidate)) {
                return true;
            }
        }
        return false;
    }

    private boolean inherits(ClassInfo owner, ClassInfo declaring, String key, boolean fromInterface) {
        MethodInfo method = methods.computeIfAbsent(declaring, TypeHierarchy::methodsByKey).get(key);
        if (method == null) {
            return false;
        }
        int access = method.accessFlags();
        if ((access & ACC_PRIVATE) != 0 || (fromInterface && (access & ACC_STATIC) != 0)) {
            return false;
        }
        return (access & (ACC_PUBLIC | ACC_PROTECTED)) != 0
                || packageOf(owner.name()).equals(packageOf(declaring.name()));
    }

    private static Map<String, MethodInfo> methodsByKey(ClassInfo info) {
        Map<String, MethodInfo> byKey = new HashMap<>();
        for (MethodInfo method : info.methods()) {
            byKey.putIfAbsent(method.name() + method.descriptor(), method);
        }
        return byKey;
    }

    private static String packageOf(String className) {
        int dot = className.lastIndexOf('.');
        return dot < 0 ? "" : className.substring(0, dot);
    }

    private Supertypes collect(ClassInfo owner) {
        List<ClassInfo> superclasses = new ArrayList<>();
        List<ClassInfo> interfaces = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        seen.add(owner.name());
        Deque<String> pending = new ArrayDeque<>(owner.interfaces());
        boolean reachesObject = false;
        boolean ambiguous = false;
        boolean limited = false;

        String next = owner.superName();
        while (true) {
            if (next == null || (OBJECT.equals(next) && !index.contains(next))) {
                reachesObject = true;
                break;
            }
            if (!index.contains(next) || !seen.add(next)) {
                break;
            }
            ClassInfo superclass = index.unique(next);
            if (superclass == null) {
                ambiguous = true;
                break;
            }
            if (superclasses.size() == MAX_SUPERTYPES) {
                limited = true;
                break;
            }
            superclasses.add(superclass);
            pending.addAll(superclass.interfaces());
            next = superclass.superName();
        }

        while (!pending.isEmpty()) {
            String name = pending.poll();
            if (!index.contains(name) || !seen.add(name)) {
                continue;
            }
            ClassInfo candidate = index.unique(name);
            if (candidate == null) {
                ambiguous = true;
            } else if ((candidate.accessFlags() & ACC_INTERFACE) != 0) {
                if (superclasses.size() + interfaces.size() == MAX_SUPERTYPES) {
                    limited = true;
                    break;
                }
                interfaces.add(candidate);
                pending.addAll(candidate.interfaces());
            }
        }
        return new Supertypes(superclasses, interfaces, reachesObject, ambiguous, limited);
    }
}
