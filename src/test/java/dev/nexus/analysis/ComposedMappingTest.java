package dev.nexus.analysis;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.nexus.domain.AnnotationInfo;
import dev.nexus.domain.ClassInfo;
import dev.nexus.domain.ClassOrigin;
import dev.nexus.domain.EnumConstant;
import dev.nexus.domain.Finding;
import dev.nexus.domain.MethodInfo;
import dev.nexus.domain.TypeName;
import dev.nexus.infrastructure.DiagnosticLog;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * Composed mapping annotations whose attributes override the mapping they carry through {@code @AliasFor}, on
 * hand-built class models. Each case has one composed annotation {@code app.Composed} and one user method.
 */
class ComposedMappingTest {

    private static final String WEB = "org.springframework.web.bind.annotation.";
    private static final String REQUEST_MAPPING = WEB + "RequestMapping";
    private static final String GET_MAPPING = WEB + "GetMapping";
    private static final String ALIAS_FOR = "org.springframework.core.annotation.AliasFor";
    private static final String PREFIX = "method app.User#run()V uses composed annotation app.Composed, ";
    private static final String SUFFIX = "; no endpoint is reported";

    @Test
    void aliasedAttributeGivenAtTheUseOverridesTheCarriedMapping() {
        ClassInfo composed = composed(mapping(GET_MAPPING, Map.of("produces", List.of("text/plain"))),
                attribute("route", List.of(), aliasFor(REQUEST_MAPPING, "attribute", "path")));

        assertEquals(List.of("GET /orders INFERRED produces=[text/plain] via=[app.Composed]"),
                endpoints(composed, Map.of("route", List.of("/orders"))));
        assertEquals(List.of("GET /single INFERRED produces=[text/plain] via=[app.Composed]"),
                endpoints(composed, Map.of("route", "/single")));
    }

    @Test
    void defaultOfTheAliasedAttributeIsUsedWhenTheUseOmitsIt() {
        ClassInfo withDefault = composed(mapping(GET_MAPPING, Map.of()),
                attribute("route", List.of("/default"), aliasFor(GET_MAPPING, "attribute", "path")));
        ClassInfo emptyDefault = composed(mapping(GET_MAPPING, Map.of()),
                attribute("route", List.of(), aliasFor(GET_MAPPING, "attribute", "path")));

        assertEquals(List.of("GET /default INFERRED produces=[] via=[app.Composed]"),
                endpoints(withDefault, Map.of()));
        assertEquals(List.of("GET  INFERRED produces=[] via=[app.Composed]"), endpoints(emptyDefault, Map.of()));
    }

    @Test
    void aliasTargetNameComesFromAttributeThenValueThenTheAttributeItself() {
        ClassInfo byValue = composed(mapping(GET_MAPPING, Map.of("value", List.of("/x"))),
                attribute("types", List.of(), aliasFor(REQUEST_MAPPING, "value", "produces")));
        ClassInfo bySameName = composed(mapping(GET_MAPPING, Map.of()),
                attribute("path", List.of(), aliasFor(GET_MAPPING)));

        assertEquals(List.of("GET /x INFERRED produces=[application/json] via=[app.Composed]"),
                endpoints(byValue, Map.of("types", List.of("application/json"))));
        assertEquals(List.of("GET /same INFERRED produces=[] via=[app.Composed]"),
                endpoints(bySameName, Map.of("path", List.of("/same"))));
    }

    @Test
    void httpMethodCanBeAliasedOnlyOnRequestMappingItself() {
        Object post = List.of(new EnumConstant(WEB + "RequestMethod", "POST"));
        ClassInfo onRequestMapping = composed(mapping(REQUEST_MAPPING, Map.of("value", List.of("/x"))),
                attribute("verbs", List.of(), aliasFor(REQUEST_MAPPING, "attribute", "method")));
        ClassInfo onShortcut = composed(mapping(GET_MAPPING, Map.of()),
                attribute("verbs", List.of(), aliasFor(REQUEST_MAPPING, "attribute", "method")));

        assertEquals(List.of("POST /x INFERRED produces=[] via=[app.Composed]"),
                endpoints(onRequestMapping, Map.of("verbs", post)));
        assertEquals(List.of("POST /x INFERRED produces=[] via=[app.Composed]"),
                endpoints(onRequestMapping, Map.of("verbs", new EnumConstant(WEB + "RequestMethod", "POST"))));
        assertEquals(List.of("ANY /x INFERRED produces=[] via=[app.Composed]"),
                endpoints(onRequestMapping, Map.of()));
        assertEquals(List.of(PREFIX + "whose attribute 'verbs' aliases mapping attribute 'method', which is not"
                + " resolved" + SUFFIX), endpoints(onShortcut, Map.of("verbs", post)));
    }

    @Test
    void attributesThatAliasTheSameTargetMustAgree() {
        ClassInfo mirrored = composed(mapping(GET_MAPPING, Map.of()),
                attribute("value", List.of(), aliasFor(REQUEST_MAPPING, "attribute", "path")),
                attribute("path", List.of(), aliasFor(REQUEST_MAPPING, "attribute", "path")));
        ClassInfo differentDefaults = composed(mapping(GET_MAPPING, Map.of()),
                attribute("first", List.of("/a"), aliasFor(REQUEST_MAPPING, "attribute", "path")),
                attribute("second", List.of("/b"), aliasFor(REQUEST_MAPPING, "attribute", "path")));
        String conflict = PREFIX + "whose attributes give different values for mapping attribute 'path'" + SUFFIX;

        assertEquals(List.of("GET /one INFERRED produces=[] via=[app.Composed]"),
                endpoints(mirrored, Map.of("value", List.of("/one"))));
        assertEquals(List.of("GET /two INFERRED produces=[] via=[app.Composed]"),
                endpoints(mirrored, Map.of("path", "/two")));
        assertEquals(List.of("GET /same INFERRED produces=[] via=[app.Composed]"),
                endpoints(mirrored, Map.of("value", "/same", "path", List.of("/same"))));
        assertEquals(List.of("GET  INFERRED produces=[] via=[app.Composed]"), endpoints(mirrored, Map.of()));
        assertEquals(List.of(conflict), endpoints(mirrored, Map.of("value", "/one", "path", "/two")));
        assertEquals(List.of(conflict), endpoints(differentDefaults, Map.of()));
        assertEquals(List.of("GET /b2 INFERRED produces=[] via=[app.Composed]"),
                endpoints(differentDefaults, Map.of("second", "/b2")));
    }

    @Test
    void overrideThatDisagreesWithTheMirrorDeclaredOnTheMappingIsAnAliasConflict() {
        ClassInfo composed = composed(mapping(GET_MAPPING, Map.of("value", List.of("/fixed"))),
                attribute("route", List.of(), aliasFor(REQUEST_MAPPING, "attribute", "path")));

        assertEquals(List.of("MAPPING_ALIAS_CONFLICT"), endpoints(composed, Map.of("route", "/other")));
        assertEquals(List.of("GET /fixed INFERRED produces=[] via=[app.Composed]"),
                endpoints(composed, Map.of("route", "/fixed")));
    }

    @Test
    void aliasFormsThatAreNotResolvedYieldADiagnosticAndNoEndpoint() {
        AnnotationInfo get = mapping(GET_MAPPING, Map.of());

        assertEquals(List.of(PREFIX + "whose attribute 'route' uses an @AliasFor that does not target the request"
                + " mapping it carries" + SUFFIX),
                endpoints(composed(get, attribute("route", List.of(), aliasFor(null, "value", "other"))), Map.of()));
        assertEquals(List.of(PREFIX + "whose attribute 'route' uses an @AliasFor that does not target the request"
                + " mapping it carries" + SUFFIX),
                endpoints(composed(get, attribute("route", List.of(), aliasFor(WEB + "PostMapping"))), Map.of()));
        assertEquals(List.of(PREFIX + "whose attribute 'route' aliases mapping attribute 'unknown', which is not"
                + " resolved" + SUFFIX),
                endpoints(composed(get, attribute("route", List.of(),
                        aliasFor(GET_MAPPING, "attribute", "unknown"))), Map.of()));
        assertEquals(List.of(PREFIX + "whose attribute 'route' has neither a value nor a default" + SUFFIX),
                endpoints(composed(get, attribute("route", null, aliasFor(GET_MAPPING, "attribute", "path"))),
                        Map.of()));
        assertEquals(List.of(PREFIX + "whose attribute 'consumes' is named like a mapping attribute but has no"
                + " @AliasFor; whether it overrides the mapping depends on the Spring version" + SUFFIX),
                endpoints(composed(get, attribute("consumes", List.of())), Map.of()));
        assertEquals(List.of(PREFIX + "which carries more than one request mapping" + SUFFIX),
                endpoints(type("app.Composed", List.of(), get, mapping(WEB + "PostMapping", Map.of())), Map.of())
                        .stream().filter(line -> line.startsWith(PREFIX)).toList());
    }

    @Test
    void attributesThatCannotChangeWhatIsReportedAreIgnored() {
        ClassInfo composed = composed(mapping(GET_MAPPING, Map.of("value", List.of("/x"))),
                attribute("value", "", new AnnotationInfo[0]),
                attribute("label", "", aliasFor(REQUEST_MAPPING, "attribute", "name")),
                attribute("note", "none"));

        assertEquals(List.of("GET /x INFERRED produces=[] via=[app.Composed]"),
                endpoints(composed, Map.of("value", "ignored", "label", "L", "note", "n")));
    }

    @Test
    void typeLevelComposedAnnotationAppliesItsAliasedPrefix() {
        ClassInfo composed = composed(mapping(REQUEST_MAPPING, Map.of()),
                attribute("prefix", List.of("/api"), aliasFor(REQUEST_MAPPING, "attribute", "path")));
        MethodInfo run = new MethodInfo("run", "()V", null, 1, List.of(), List.of(),
                List.of(mapping(GET_MAPPING, Map.of("value", List.of("/items")))), true, 1, null);
        ClassInfo user = type("app.User", List.of(run), new AnnotationInfo("app.Composed", "Lapp/Composed;", true,
                Map.of("prefix", "/v2")));

        assertEquals(List.of("GET /v2/items INFERRED produces=[] via=[app.Composed]"),
                analyze(List.of(composed, user)));
    }

    /** Endpoints of one user method annotated with the composed annotation, or the diagnostics when there are none. */
    private static List<String> endpoints(ClassInfo composed, Map<String, Object> useValues) {
        MethodInfo run = new MethodInfo("run", "()V", null, 1, List.of(), List.of(),
                List.of(new AnnotationInfo("app.Composed", "Lapp/Composed;", true, useValues)), true, 1, null);
        return analyze(List.of(composed, type("app.User", List.of(run))));
    }

    private static List<String> analyze(List<ClassInfo> classes) {
        DiagnosticLog log = new DiagnosticLog(100);
        List<Finding> findings = new EndpointAnalyzer().analyze(classes, new ClassIndex(classes), List.of(),
                new FindingFactory("ab".repeat(32)), log);
        if (findings.isEmpty()) {
            return log.sorted().stream().map(d -> d.code().equals("COMPOSED_MAPPING_UNSUPPORTED") ? d.message()
                    : d.code()).toList();
        }
        List<String> lines = new ArrayList<>();
        for (Finding finding : findings) {
            lines.add(finding.value().get("httpMethod") + " " + finding.value().get("path") + " " + finding.status()
                    + " produces=" + finding.value().get("produces") + " via=" + finding.value().get("viaAnnotations"));
        }
        assertEquals(List.of(), log.sorted(), "an endpoint was reported together with a diagnostic");
        return lines;
    }

    private static ClassInfo composed(AnnotationInfo carried, MethodInfo... attributes) {
        return type("app.Composed", List.of(attributes), carried);
    }

    private static ClassInfo type(String name, List<MethodInfo> methods, AnnotationInfo... annotations) {
        return new ClassInfo(name.replace('.', '/') + ".class", ClassOrigin.APPLICATION, null, name, 61, 0, 1,
                List.of(), "java.lang.Object", List.of(), null, null, List.of(annotations), List.of(), methods,
                List.of());
    }

    private static MethodInfo attribute(String name, Object defaultValue, AnnotationInfo... annotations) {
        return new MethodInfo(name, "()[Ljava/lang/String;", null, 0x401, List.of(), List.of(),
                List.of(annotations), false, 0, null, defaultValue);
    }

    private static AnnotationInfo mapping(String typeName, Map<String, Object> values) {
        return new AnnotationInfo(typeName, "L" + typeName.replace('.', '/') + ";", true, values);
    }

    /** {@code @AliasFor}; a null target leaves out the {@code annotation} attribute, extra pairs are name and value. */
    private static AnnotationInfo aliasFor(String targetAnnotation, String... nameAndValue) {
        Map<String, Object> values = new java.util.LinkedHashMap<>();
        if (targetAnnotation != null) {
            values.put("annotation", new TypeName(targetAnnotation));
        }
        for (int index = 0; index < nameAndValue.length; index += 2) {
            values.put(nameAndValue[index], nameAndValue[index + 1]);
        }
        return mapping(ALIAS_FOR, values);
    }
}
