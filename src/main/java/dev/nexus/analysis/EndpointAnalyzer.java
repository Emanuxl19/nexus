package dev.nexus.analysis;

import dev.nexus.domain.AnnotationInfo;
import dev.nexus.domain.CallEdge;
import dev.nexus.domain.ClassInfo;
import dev.nexus.domain.EnumConstant;
import dev.nexus.domain.Evidence;
import dev.nexus.domain.EvidenceStatus;
import dev.nexus.domain.Finding;
import dev.nexus.domain.MethodInfo;
import dev.nexus.infrastructure.DiagnosticLog;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Reports request mappings declared with the Spring MVC/WebFlux annotations, matched by annotation type. This is
 * what the class files declare; whether a route is exposed at run time (bean registration, context path, servlet
 * mapping, property placeholders, programmatic routes) is not determined.
 *
 * <p>A composed annotation, defined in the artifact and itself annotated with one request mapping, contributes
 * that mapping when none of its attributes is an {@code @AliasFor}: only then is the mapping the same at every
 * place the annotation is used. Such endpoints are INFERRED, not OBSERVED.
 */
public final class EndpointAnalyzer {

    private static final String PACKAGE = "org.springframework.web.bind.annotation.";
    private static final String REQUEST_MAPPING = PACKAGE + "RequestMapping";
    private static final Map<String, String> SHORTCUTS = Map.of(
            PACKAGE + "GetMapping", "GET",
            PACKAGE + "PostMapping", "POST",
            PACKAGE + "PutMapping", "PUT",
            PACKAGE + "DeleteMapping", "DELETE",
            PACKAGE + "PatchMapping", "PATCH");
    private static final Set<String> STEREOTYPES = Set.of(
            "org.springframework.stereotype.Controller", PACKAGE + "RestController");
    private static final Set<String> ROUTER_OWNERS = Set.of(
            "org.springframework.web.reactive.function.server.RouterFunctions",
            "org.springframework.web.servlet.function.RouterFunctions");
    private static final String ALIAS_FOR = "org.springframework.core.annotation.AliasFor";
    private static final String ANY = "ANY";

    private static final List<String> LIMITATIONS = List.of(
            "Runtime routing not verified",
            "Context path, servlet mapping and property placeholders are not applied");
    private static final String COMPOSED_LIMITATION =
            "Mapping declared through a composed annotation; resolved from its meta-annotation only";

    private record Mapping(String annotation, boolean aliasConflict, List<String> paths, List<String> methods,
            List<String> consumes, List<String> produces, List<String> params, List<String> headers) {
    }

    /** A mapping annotation and, when it was reached through a composed annotation, the name of that annotation. */
    private record Declared(AnnotationInfo mapping, String via) {
    }

    public List<Finding> analyze(List<ClassInfo> classes, ClassIndex index, List<CallEdge> callEdges,
            FindingFactory factory, DiagnosticLog log) {
        List<Finding> findings = new ArrayList<>();
        for (ClassInfo info : classes) {
            analyzeClass(info, index, factory, log, findings);
        }
        reportProgrammaticRoutes(callEdges, log);
        return findings;
    }

    private void analyzeClass(ClassInfo info, ClassIndex index, FindingFactory factory, DiagnosticLog log,
            List<Finding> findings) {
        List<Declared> classMappings = new ArrayList<>();
        boolean classUsable = declared(info.annotations(), index, "type " + info.name(),
                "no endpoint is reported for its methods", info.entry(), log, classMappings);
        Mapping classMapping = null;
        String classVia = null;
        if (classMappings.size() > 1) {
            log.warning("MULTIPLE_MAPPING_ANNOTATIONS",
                    "type declares more than one request mapping annotation; its methods are not reported",
                    info.entry());
            classUsable = false;
        } else if (classMappings.size() == 1) {
            classMapping = parse(classMappings.get(0).mapping());
            classVia = classMappings.get(0).via();
            if (classMapping.aliasConflict()) {
                log.warning("MAPPING_ALIAS_CONFLICT",
                        "type-level mapping declares different 'value' and 'path'; no endpoint is reported for "
                                + info.name(), info.entry());
                classUsable = false;
            }
        }

        boolean stereotype = info.annotations().stream().anyMatch(a -> STEREOTYPES.contains(a.typeName()));
        int mappedMethods = 0;
        for (MethodInfo method : info.methods()) {
            String methodLabel = info.name() + "#" + method.name() + method.descriptor();
            List<Declared> mappings = new ArrayList<>();
            boolean methodUsable = declared(method.annotations(), index, "method " + methodLabel,
                    "no endpoint is reported", info.entry(), log, mappings);
            if (mappings.isEmpty()) {
                continue;
            }
            mappedMethods++;
            if (!classUsable || !methodUsable) {
                continue;
            }
            if (mappings.size() > 1) {
                log.warning("MULTIPLE_MAPPING_ANNOTATIONS",
                        "method " + methodLabel + " declares more than one request mapping annotation; no endpoint"
                                + " is reported", info.entry());
                continue;
            }
            Mapping mapping = parse(mappings.get(0).mapping());
            if (mapping.aliasConflict()) {
                log.warning("MAPPING_ALIAS_CONFLICT",
                        "method " + methodLabel + " declares different 'value' and 'path'; no endpoint is reported",
                        info.entry());
                continue;
            }
            List<String> via = new ArrayList<>();
            if (classVia != null) {
                via.add(classVia);
            }
            if (mappings.get(0).via() != null) {
                via.add(mappings.get(0).via());
            }
            emit(info, method, classMapping, mapping, via, stereotype, factory, log, findings);
        }
        if (mappedMethods > 0) {
            reportInheritance(info, classMapping, index, log);
        }
    }

    private void emit(ClassInfo info, MethodInfo method, Mapping classMapping, Mapping mapping, List<String> via,
            boolean stereotype, FindingFactory factory, DiagnosticLog log, List<Finding> findings) {
        List<String> classPaths = classMapping == null ? List.of() : classMapping.paths();
        Set<String> paths = new TreeSet<>();
        for (String prefix : classPaths.isEmpty() ? List.of("") : classPaths) {
            for (String suffix : mapping.paths().isEmpty() ? List.of("") : mapping.paths()) {
                paths.add(combine(prefix, suffix));
            }
        }
        Set<String> methods = new TreeSet<>(mapping.methods());
        if (classMapping != null) {
            methods.addAll(classMapping.methods());
        }
        if (methods.isEmpty()) {
            methods.add(ANY);
        }
        // Spring lets method-level consumes/produces override the type level, while params/headers accumulate.
        List<String> consumes = override(classMapping == null ? List.of() : classMapping.consumes(),
                mapping.consumes());
        List<String> produces = override(classMapping == null ? List.of() : classMapping.produces(),
                mapping.produces());
        List<String> params = union(classMapping == null ? List.of() : classMapping.params(), mapping.params());
        List<String> headers = union(classMapping == null ? List.of() : classMapping.headers(), mapping.headers());

        // The mapping of a composed annotation is not written on the element itself, so it is inferred.
        EvidenceStatus status = via.isEmpty() ? EvidenceStatus.OBSERVED : EvidenceStatus.INFERRED;
        List<String> limitations = new ArrayList<>(LIMITATIONS);
        if (!via.isEmpty()) {
            limitations.add(COMPOSED_LIMITATION);
        }

        String subject = info.name() + "#" + method.name() + method.descriptor();
        Evidence evidence = new Evidence(info.entry(), info.name(), method.name(), method.descriptor(), null, null,
                Evidence.CLASSFILE_ANNOTATION);
        for (String path : paths) {
            boolean placeholder = path.contains("${") || path.contains("#{");
            if (placeholder) {
                log.warning("MAPPING_PLACEHOLDER_UNRESOLVED",
                        "mapping of " + subject + " contains a placeholder; the declared text is reported"
                                + " unresolved", info.entry());
            }
            for (String httpMethod : methods) {
                Map<String, Object> value = new LinkedHashMap<>();
                value.put("httpMethod", httpMethod);
                value.put("path", path);
                value.put("consumes", consumes);
                value.put("produces", produces);
                value.put("params", params);
                value.put("headers", headers);
                value.put("mappingAnnotation", mapping.annotation());
                value.put("controllerStereotype", stereotype);
                value.put("unresolvedPlaceholder", placeholder);
                if (!via.isEmpty()) {
                    value.put("viaAnnotations", via);
                }
                findings.add(factory.create(Finding.DECLARED_ENDPOINT, status, subject, value, evidence,
                        limitations));
            }
        }
    }

    private void reportInheritance(ClassInfo info, Mapping classMapping, ClassIndex index, DiagnosticLog log) {
        if (info.modifiers().contains("interface") || info.modifiers().contains("abstract")) {
            log.warning("MAPPING_ON_ABSTRACT_TYPE",
                    "mappings are declared on interface or abstract type " + info.name() + "; they are reported"
                            + " on that type and inheritance by implementing classes is not resolved",
                    info.entry());
        }
        if (classMapping != null) {
            return;
        }
        List<String> supertypes = new ArrayList<>(info.interfaces());
        if (info.superName() != null) {
            supertypes.add(info.superName());
        }
        for (String supertype : supertypes) {
            ClassInfo parent = index.unique(supertype);
            if (parent != null && !known(parent.annotations()).isEmpty()) {
                log.warning("MAPPING_INHERITANCE_NOT_RESOLVED",
                        "supertype " + parent.name() + " declares a type-level mapping that is not applied to "
                                + info.name(), info.entry());
            }
        }
    }

    private void reportProgrammaticRoutes(List<CallEdge> callEdges, DiagnosticLog log) {
        Set<String> entries = new TreeSet<>();
        for (CallEdge edge : callEdges) {
            if (edge.site().owner() != null && ROUTER_OWNERS.contains(edge.site().owner())) {
                entries.add(edge.site().caller().entry());
            }
        }
        for (String entry : entries) {
            log.warning("PROGRAMMATIC_ROUTES_NOT_ANALYZED",
                    "class references RouterFunctions; programmatically registered routes are not reported", entry);
        }
    }

    private static List<AnnotationInfo> known(List<AnnotationInfo> annotations) {
        List<AnnotationInfo> found = new ArrayList<>();
        for (AnnotationInfo annotation : annotations) {
            if (isMapping(annotation.typeName())) {
                found.add(annotation);
            }
        }
        return found;
    }

    private static boolean isMapping(String typeName) {
        return REQUEST_MAPPING.equals(typeName) || SHORTCUTS.containsKey(typeName);
    }

    /**
     * Collects the mappings an element declares, directly or through a composed annotation defined in the
     * artifact. Returns false, after a diagnostic, when a composed annotation carries a mapping that cannot be
     * resolved; the element then gets no endpoint, because the unresolved mapping could change it.
     */
    private static boolean declared(List<AnnotationInfo> annotations, ClassIndex index, String label,
            String consequence, String entry, DiagnosticLog log, List<Declared> found) {
        boolean usable = true;
        for (AnnotationInfo annotation : annotations) {
            if (isMapping(annotation.typeName())) {
                found.add(new Declared(annotation, null));
                continue;
            }
            ClassInfo type = index.unique(annotation.typeName());
            List<AnnotationInfo> carried = type == null ? List.of() : known(type.annotations());
            if (carried.isEmpty()) {
                continue;
            }
            String problem = null;
            if (carried.size() > 1) {
                problem = "which carries more than one request mapping";
            } else if (declaresAlias(type)) {
                problem = "whose attributes override the mapping through @AliasFor";
            }
            if (problem == null) {
                found.add(new Declared(carried.get(0), type.name()));
            } else {
                usable = false;
                log.warning("COMPOSED_MAPPING_UNSUPPORTED", label + " uses composed annotation " + type.name()
                        + ", " + problem + "; " + consequence, entry);
            }
        }
        return usable;
    }

    private static boolean declaresAlias(ClassInfo annotationType) {
        for (MethodInfo attribute : annotationType.methods()) {
            for (AnnotationInfo annotation : attribute.annotations()) {
                if (ALIAS_FOR.equals(annotation.typeName())) {
                    return true;
                }
            }
        }
        return false;
    }

    private static Mapping parse(AnnotationInfo annotation) {
        List<String> value = strings(annotation.values().get("value"));
        List<String> path = strings(annotation.values().get("path"));
        boolean conflict = value != null && path != null && !value.equals(path);
        List<String> paths = value != null ? value : path != null ? path : List.of();

        List<String> methods = new ArrayList<>();
        String shortcut = SHORTCUTS.get(annotation.typeName());
        if (shortcut != null) {
            methods.add(shortcut);
        } else if (annotation.values().get("method") instanceof List<?> declared) {
            for (Object item : declared) {
                if (item instanceof EnumConstant constant) {
                    methods.add(constant.constant());
                }
            }
        }
        return new Mapping(annotation.typeName(), conflict, paths, methods,
                orEmpty(strings(annotation.values().get("consumes"))),
                orEmpty(strings(annotation.values().get("produces"))),
                orEmpty(strings(annotation.values().get("params"))),
                orEmpty(strings(annotation.values().get("headers"))));
    }

    /** Returns null when the attribute is absent, which is different from an explicitly empty array. */
    private static List<String> strings(Object value) {
        if (value == null) {
            return null;
        }
        List<String> result = new ArrayList<>();
        if (value instanceof String text) {
            result.add(text);
        } else if (value instanceof List<?> list) {
            for (Object item : list) {
                if (item instanceof String text) {
                    result.add(text);
                }
            }
        }
        return List.copyOf(result);
    }

    private static List<String> orEmpty(List<String> values) {
        return values == null ? List.of() : values;
    }

    private static List<String> override(List<String> typeLevel, List<String> methodLevel) {
        return methodLevel.isEmpty() ? typeLevel : methodLevel;
    }

    private static List<String> union(List<String> first, List<String> second) {
        Set<String> all = new LinkedHashSet<>(first);
        all.addAll(second);
        return List.copyOf(all);
    }

    /** Joins a type-level and a method-level pattern with exactly one slash; an empty side contributes nothing. */
    static String combine(String prefix, String suffix) {
        if (prefix.isEmpty()) {
            return suffix;
        }
        if (suffix.isEmpty()) {
            return prefix;
        }
        boolean prefixSlash = prefix.endsWith("/");
        boolean suffixSlash = suffix.startsWith("/");
        if (prefixSlash && suffixSlash) {
            return prefix + suffix.substring(1);
        }
        if (prefixSlash || suffixSlash) {
            return prefix + suffix;
        }
        return prefix + "/" + suffix;
    }
}
