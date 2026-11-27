package dev.nexus.analysis;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.nexus.archive.ArchiveScan;
import dev.nexus.archive.PomCoordinates;
import dev.nexus.domain.AnnotationInfo;
import dev.nexus.domain.CallEdge;
import dev.nexus.domain.CallKind;
import dev.nexus.domain.CallSite;
import dev.nexus.domain.ClassInfo;
import dev.nexus.domain.ClassOrigin;
import dev.nexus.domain.Dependency;
import dev.nexus.domain.Diagnostic;
import dev.nexus.domain.Evidence;
import dev.nexus.domain.EvidenceStatus;
import dev.nexus.domain.ExternalPackage;
import dev.nexus.domain.Finding;
import dev.nexus.domain.MethodId;
import dev.nexus.domain.MethodInfo;
import dev.nexus.domain.Resolution;
import dev.nexus.domain.StringConstant;
import dev.nexus.infrastructure.DiagnosticLog;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** The analyzers called directly on hand-built model objects, one decision at a time. */
class AnalysisUnitsTest {

    private static final String WEB = "org.springframework.web.bind.annotation.";
    private static final String ENTRY = "app/Demo.class";

    private final FindingFactory factory = new FindingFactory("0".repeat(64));

    @Test
    void pathsAreJoinedWithExactlyOneSlash() {
        assertEquals("/a/b", EndpointAnalyzer.combine("/a/", "/b"));
        assertEquals("/a/b", EndpointAnalyzer.combine("/a", "/b"));
        assertEquals("/a/b", EndpointAnalyzer.combine("/a/", "b"));
        assertEquals("/a/b", EndpointAnalyzer.combine("/a", "b"));
        assertEquals("/b", EndpointAnalyzer.combine("", "/b"));
        assertEquals("/a", EndpointAnalyzer.combine("/a", ""));
    }

    @Test
    void typeLevelProblemsSuppressTheEndpointsAndAreNamed() {
        MethodInfo mapped = method("list", annotation(WEB + "GetMapping", Map.of("value", List.of("/x"))));

        ClassInfo twoMappings = type("app.Two", List.of(), null, List.of(mapped),
                annotation(WEB + "RequestMapping", Map.of()), annotation(WEB + "GetMapping", Map.of()));
        assertEquals(List.of("MULTIPLE_MAPPING_ANNOTATIONS"), endpointCodes(List.of(twoMappings), List.of()));
        assertTrue(endpoints(List.of(twoMappings), List.of()).isEmpty());

        ClassInfo conflict = type("app.Conflict", List.of(), null, List.of(mapped),
                annotation(WEB + "RequestMapping", Map.of("value", List.of("/a"), "path", List.of("/b"))));
        assertEquals(List.of("MAPPING_ALIAS_CONFLICT"), endpointCodes(List.of(conflict), List.of()));
        assertTrue(endpoints(List.of(conflict), List.of()).isEmpty());
    }

    @Test
    void methodLevelProblemsSuppressOnlyThatMethod() {
        MethodInfo good = method("good", annotation(WEB + "GetMapping", Map.of("value", List.of("/ok"))));
        MethodInfo twice = method("twice", annotation(WEB + "GetMapping", Map.of()),
                annotation(WEB + "PostMapping", Map.of()));
        ClassInfo info = type("app.Mixed", List.of(), null, List.of(good, twice));

        assertEquals(List.of("MULTIPLE_MAPPING_ANNOTATIONS"), endpointCodes(List.of(info), List.of()));
        List<Finding> findings = endpoints(List.of(info), List.of());
        assertEquals(1, findings.size());
        assertEquals("/ok", findings.get(0).value().get("path"));
        assertEquals("GET", findings.get(0).value().get("httpMethod"));
    }

    @Test
    void composedAnnotationContributesTheMappingOfItsMetaAnnotation() {
        ClassInfo prefix = type("app.Api", List.of("annotation"), null, List.of(),
                annotation(WEB + "RequestMapping", Map.of("value", List.of("/api"))));
        ClassInfo get = type("app.ApiGet", List.of("annotation"), null, List.of(method("note")),
                annotation(WEB + "GetMapping", Map.of("value", List.of("/items"))));
        ClassInfo composedBoth = type("app.Both", List.of(), null,
                List.of(method("list", annotation("app.ApiGet", Map.of("note", "x")))),
                annotation("app.Api", Map.of()));
        ClassInfo composedMethodOnly = type("app.MethodOnly", List.of(), null,
                List.of(method("list", annotation("app.ApiGet", Map.of()))),
                annotation(WEB + "RequestMapping", Map.of("value", List.of("/direct"))));
        ClassInfo plain = type("app.Plain", List.of(), null,
                List.of(method("list", annotation(WEB + "GetMapping", Map.of("value", List.of("/items"))))));
        List<ClassInfo> classes = List.of(prefix, get, composedBoth, composedMethodOnly, plain);

        assertEquals(List.of(), endpointCodes(classes, List.of()));
        assertEquals(List.of(
                "app.Both GET /api/items INFERRED [app.Api, app.ApiGet] 3",
                "app.MethodOnly GET /direct/items INFERRED [app.ApiGet] 3",
                "app.Plain GET /items OBSERVED null 2"),
                endpoints(classes, List.of()).stream().map(f -> f.subject().substring(0, f.subject().indexOf('#'))
                        + " " + f.value().get("httpMethod") + " " + f.value().get("path") + " " + f.status() + " "
                        + f.value().get("viaAnnotations") + " " + f.limitations().size()).toList());
        assertEquals(WEB + "GetMapping", endpoints(classes, List.of()).get(0).value().get("mappingAnnotation"));
    }

    @Test
    void composedAnnotationThatCannotBeResolvedIsDiagnosedAndYieldsNoEndpoint() {
        AnnotationInfo aliasFor = annotation("org.springframework.core.annotation.AliasFor", Map.of());
        ClassInfo aliased = type("app.Aliased", List.of("annotation"), null,
                List.of(method("plain"), method("route", aliasFor)), annotation(WEB + "GetMapping", Map.of()));
        ClassInfo twice = type("app.Twice", List.of("annotation"), null, List.of(),
                annotation(WEB + "GetMapping", Map.of()), annotation(WEB + "PostMapping", Map.of()));
        ClassInfo onMethod = type("app.OnMethod", List.of(), null, List.of(
                method("first", annotation("app.Aliased", Map.of())),
                method("second", annotation("app.Twice", Map.of()))));
        ClassInfo onType = type("app.OnType", List.of(), null,
                List.of(method("list", annotation(WEB + "GetMapping", Map.of()))),
                annotation("app.Aliased", Map.of()));
        List<ClassInfo> classes = List.of(aliased, twice, onMethod, onType);
        DiagnosticLog log = new DiagnosticLog(100);

        List<Finding> findings = new EndpointAnalyzer().analyze(classes, new ClassIndex(classes), List.of(),
                factory, log);

        assertTrue(findings.isEmpty());
        assertEquals(List.of(
                "method app.OnMethod#first()V uses composed annotation app.Aliased, whose attribute 'route' uses"
                        + " an @AliasFor that does not target the request mapping it carries; no endpoint is"
                        + " reported",
                "method app.OnMethod#second()V uses composed annotation app.Twice, which carries more than one"
                        + " request mapping; no endpoint is reported",
                "type app.OnType uses composed annotation app.Aliased, whose attribute 'route' uses an @AliasFor"
                        + " that does not target the request mapping it carries; no endpoint is reported for its"
                        + " methods",
                // app.Twice is itself a type with two mappings.
                "MULTIPLE_MAPPING_ANNOTATIONS"),
                log.sorted().stream().map(d -> d.code().equals("COMPOSED_MAPPING_UNSUPPORTED") ? d.message()
                        : d.code()).toList());
    }

    @Test
    void directAndComposedMappingsOnTheSameElementCountAsMultiple() {
        ClassInfo get = type("app.ApiGet", List.of("annotation"), null, List.of(),
                annotation(WEB + "GetMapping", Map.of()));
        ClassInfo user = type("app.User", List.of(), null, List.of(method("both",
                annotation("app.ApiGet", Map.of()), annotation(WEB + "PostMapping", Map.of()))));
        ClassInfo unrelated = type("app.Marked", List.of(), null, List.of(method("list",
                annotation("app.User", Map.of()), annotation("ext.Unknown", Map.of()),
                annotation(WEB + "GetMapping", Map.of("value", List.of("/ok"))))));

        assertEquals(List.of("MULTIPLE_MAPPING_ANNOTATIONS"),
                endpointCodes(List.of(get, user, unrelated), List.of()));
        assertEquals(List.of("/ok"), endpoints(List.of(get, user, unrelated), List.of()).stream()
                .map(f -> f.value().get("path")).toList());
    }

    @Test
    void placeholderIsFlaggedOnlyWhereItAppears() {
        MethodInfo plain = method("plain", annotation(WEB + "GetMapping", Map.of("value", List.of("/plain"))));
        MethodInfo dynamic = method("dynamic", annotation(WEB + "GetMapping", Map.of("value", "${base}/x")));
        ClassInfo info = type("app.Paths", List.of(), null, List.of(plain, dynamic));

        assertEquals(List.of("MAPPING_PLACEHOLDER_UNRESOLVED"), endpointCodes(List.of(info), List.of()));
        Map<Object, Object> flagByPath = Map.of(
                endpoints(List.of(info), List.of()).get(0).value().get("path"),
                endpoints(List.of(info), List.of()).get(0).value().get("unresolvedPlaceholder"),
                endpoints(List.of(info), List.of()).get(1).value().get("path"),
                endpoints(List.of(info), List.of()).get(1).value().get("unresolvedPlaceholder"));
        assertEquals(Map.of("/plain", false, "${base}/x", true), flagByPath);
    }

    @Test
    void mappingOnASupertypeIsReportedWhenTheTypeHasNoneOfItsOwn() {
        MethodInfo mapped = method("list", annotation(WEB + "GetMapping", Map.of("value", List.of("/x"))));
        ClassInfo base = type("app.Base", List.of(), null, List.of(),
                annotation(WEB + "RequestMapping", Map.of("value", List.of("/base"))));
        ClassInfo contract = type("app.Contract", List.of("interface"), null, List.of(),
                annotation(WEB + "RequestMapping", Map.of("value", List.of("/contract"))));

        ClassInfo viaSuperclass = type("app.Child", List.of(), "app.Base", List.of(mapped));
        assertEquals(List.of("MAPPING_INHERITANCE_NOT_RESOLVED"),
                endpointCodes(List.of(base, viaSuperclass), List.of()));

        ClassInfo viaInterface = new ClassInfo(ENTRY, ClassOrigin.APPLICATION, null, "app.Impl", 61, 0, 1,
                List.of(), null, List.of("app.Contract"), null, null, List.of(), List.of(), List.of(mapped),
                List.of());
        assertEquals(List.of("MAPPING_INHERITANCE_NOT_RESOLVED"),
                endpointCodes(List.of(contract, viaInterface), List.of()));

        ClassInfo withOwnMapping = type("app.Own", List.of(), "app.Base", List.of(mapped),
                annotation(WEB + "RequestMapping", Map.of("value", List.of("/own"))));
        assertEquals(List.of(), endpointCodes(List.of(base, withOwnMapping), List.of()));

        ClassInfo abstractType = type("app.Abstract", List.of("abstract"), null, List.of(mapped));
        assertEquals(List.of("MAPPING_ON_ABSTRACT_TYPE"), endpointCodes(List.of(abstractType), List.of()));
    }

    @Test
    void routerFunctionsReferenceIsReportedOncePerEntry() {
        CallEdge first = edge(site("a/Routes.class", "app.Routes", 0, "INVOKESTATIC",
                "org.springframework.web.servlet.function.RouterFunctions", "route"));
        CallEdge second = edge(site("a/Routes.class", "app.Routes", 1, "INVOKESTATIC",
                "org.springframework.web.reactive.function.server.RouterFunctions", "route"));
        CallEdge unrelated = edge(site("a/Other.class", "app.Other", 0, "INVOKESTATIC", "app.Helper", "route"));
        DiagnosticLog log = new DiagnosticLog(100);

        new EndpointAnalyzer().analyze(List.of(), new ClassIndex(List.of()), List.of(first, second, unrelated),
                factory, log);

        assertEquals(List.of("PROGRAMMATIC_ROUTES_NOT_ANALYZED@a/Routes.class"),
                log.sorted().stream().map(d -> d.code() + "@" + d.entry()).toList());
    }

    @Test
    void findingIdentityCoversNestedValues() {
        assertEquals("{a={k=1;};b=[\"x\",\"y\\\"z\",];}",
                FindingFactory.canonical(Map.of("b", List.of("x", "y\"z"), "a", Map.of("k", 1))));

        Evidence evidence = new Evidence(ENTRY, "app.Demo", null, null, null, null, Evidence.CLASSFILE_ANNOTATION);
        Finding one = factory.create("KIND", EvidenceStatus.OBSERVED, "s", Map.of("v", List.of("a")), evidence,
                List.of());
        Finding other = factory.create("KIND", EvidenceStatus.OBSERVED, "s", Map.of("v", List.of("b")), evidence,
                List.of());
        Finding nested = factory.create("KIND", EvidenceStatus.OBSERVED, "s", Map.of("v", Map.of("k", "a")),
                evidence, List.of());
        assertNotEquals(one.id(), other.id());
        assertNotEquals(one.id(), nested.id());
        assertEquals(32, one.id().length());

        Evidence noEntry = new Evidence(null, "app.Demo", null, null, null, null, Evidence.CLASSFILE_ANNOTATION);
        assertThrows(IllegalStateException.class,
                () -> factory.create("KIND", EvidenceStatus.OBSERVED, "s", Map.of(), noEntry, List.of()));
        assertThrows(IllegalStateException.class,
                () -> factory.create("KIND", EvidenceStatus.OBSERVED, "s", Map.of(), null, List.of()));
    }

    @Test
    void transactionalAndQueryAnnotationsBecomeFindingsWithTheirScope() {
        MethodInfo method = method("find",
                annotation("jakarta.transaction.Transactional", Map.of()),
                annotation("org.springframework.data.jpa.repository.Query",
                        Map.of("value", "select u from User u where u.name = 'bob'")),
                annotation("jakarta.persistence.NamedQuery", Map.of("query", "select 1 from dual where x = 42")),
                annotation("javax.persistence.NamedQuery", Map.of("name", "noText")));
        ClassInfo info = type("app.Repo", List.of(), null, List.of(method),
                annotation("org.springframework.transaction.annotation.Transactional", Map.of()),
                annotation("app.Unrelated", Map.of()));

        List<Finding> findings = new IndicatorAnalyzer().analyze(List.of(info), List.of(), List.of(), factory);

        assertEquals(List.of("TRANSACTIONAL_ANNOTATION", "TRANSACTIONAL_ANNOTATION", "QUERY_ANNOTATION",
                "QUERY_ANNOTATION", "QUERY_ANNOTATION"), findings.stream().map(Finding::kind).toList());
        assertEquals("TYPE", findings.get(0).value().get("scope"));
        assertEquals("app.Repo", findings.get(0).subject());
        assertEquals("METHOD", findings.get(1).value().get("scope"));
        assertEquals("app.Repo#find()V", findings.get(1).subject());
        assertEquals("select u from User u where u.name = '<redacted>'", findings.get(2).value().get("query"));
        assertEquals("select <redacted> from dual where x = <redacted>", findings.get(3).value().get("query"));
        assertEquals(false, findings.get(3).value().get("truncated"));
        assertEquals(Set.of("annotation"), findings.get(4).value().keySet());
    }

    @Test
    void jdbcAndJpaCallsAreIndicatorsAndDynamicSitesAreNot() {
        CallEdge jpa = edge(site(ENTRY, "app.Demo", 3, "INVOKEINTERFACE", "jakarta.persistence.EntityManager",
                "createQuery"));
        CallEdge jpaOtherMethod = edge(site(ENTRY, "app.Demo", 4, "INVOKEINTERFACE",
                "jakarta.persistence.EntityManager", "close"));
        CallEdge dynamic = edge(site(ENTRY, "app.Demo", 5, "INVOKEDYNAMIC", null, "createQuery"));
        StringConstant sql = new StringConstant(new MethodId(ENTRY, "app.Demo", "run", "()V"), 7, 12,
                "delete from audit where id = 9");

        List<Finding> findings = new IndicatorAnalyzer().analyze(List.of(), List.of(jpa, jpaOtherMethod, dynamic),
                List.of(sql), factory);

        assertEquals(List.of("JPA_CALL", "SQL_STRING"), findings.stream().map(Finding::kind).toList());
        assertEquals("app.Demo#run()V@3", findings.get(0).subject());
        assertEquals("delete from audit where id = <redacted>", findings.get(1).value().get("sql"));
        assertEquals(30, findings.get(1).value().get("originalLength"));
    }

    @Test
    void sqlRecognitionAndTruncationHaveExactBoundaries() {
        assertTrue(SqlText.looksLikeSql("drop table x"));
        assertFalse(SqlText.looksLikeSql("drop table "));
        assertTrue(SqlText.looksLikeSql("select a from b " + "x".repeat(5_000)));
        assertFalse(SqlText.looksLikeSql("x".repeat(4_096) + " select a from b "));

        assertFalse(SqlText.truncated("select a from b"));
        String filler = "select a from b where " + "c ".repeat(300);
        assertTrue(SqlText.truncated(filler));
        assertEquals(240, SqlText.redact(filler).length());
        String justUnder = "select a from b where " + "c".repeat(217);
        assertEquals(239, SqlText.redact(justUnder).length());
        assertFalse(SqlText.truncated(justUnder));
        assertTrue(SqlText.truncated("select a from b" + " ".repeat(4_090)));
        assertEquals("select a from b", SqlText.redact("select a from b" + " ".repeat(4_081) + "'secret'"));
    }

    @Test
    void callReferencesAreClassifiedAndOrderedByCallerThenOrdinal() {
        ClassInfo owner = type("app.Owner", List.of(), null, List.of(method("known")));
        ClassInfo twinA = type("app.Twin", List.of(), null, List.of());
        ClassInfo twinB = type("app.Twin", List.of(), null, List.of());
        ClassIndex index = new ClassIndex(List.of(owner, twinA, twinB));
        assertTrue(index.ambiguous("app.Twin"));
        assertFalse(index.ambiguous("app.Owner"));
        assertFalse(index.ambiguous("app.Missing"));

        List<CallSite> sites = List.of(
                site("b.class", "app.B", 0, "INVOKEVIRTUAL", "app.Twin", "any"),
                site("a.class", "app.A", 2, "INVOKESTATIC", "app.Owner", "missing"),
                site("a.class", "app.A", 1, "INVOKEINTERFACE", "ext.Thing", "call"),
                site("a.class", "app.A", 0, "INVOKEVIRTUAL", "app.Owner", "known"));

        List<CallEdge> edges = new CallReferenceAnalyzer().analyze(sites, index, new DiagnosticLog(10));

        assertEquals(List.of(
                "a.class@0 VIRTUAL_REFERENCE DECLARED_IN_ARTIFACT",
                "a.class@1 INTERFACE_REFERENCE EXTERNAL",
                "a.class@2 UNRESOLVED NOT_DECLARED_ON_OWNER",
                "b.class@0 UNRESOLVED AMBIGUOUS_OWNER"),
                edges.stream().map(e -> e.site().caller().entry() + "@" + e.site().instructionOrdinal() + " "
                        + e.kind() + " " + e.resolution()).toList());
        assertEquals(ENTRY, edges.get(0).targetEntry());
        assertNull(edges.get(1).targetEntry());
    }

    @Test
    void callerOrderUsesClassThenMethodThenDescriptor() {
        ClassIndex index = new ClassIndex(List.of());
        CallSite byDescriptor = new CallSite(new MethodId("e", "app.A", "m", "(I)V"), 0, null, "INVOKESTATIC",
                "x.Y", "z", "()V", null);
        CallSite byName = new CallSite(new MethodId("e", "app.A", "n", "()V"), 0, null, "INVOKESTATIC", "x.Y", "z",
                "()V", null);
        CallSite byClass = new CallSite(new MethodId("e", "app.B", "a", "()V"), 0, null, "INVOKESTATIC", "x.Y",
                "z", "()V", null);
        CallSite first = new CallSite(new MethodId("e", "app.A", "m", "()V"), 0, null, "INVOKESTATIC", "x.Y", "z",
                "()V", null);

        List<CallEdge> edges = new CallReferenceAnalyzer().analyze(List.of(byClass, byName, byDescriptor, first),
                index, new DiagnosticLog(10));

        assertEquals(List.of("app.A#m()V", "app.A#m(I)V", "app.A#n()V", "app.B#a()V"),
                edges.stream().map(e -> e.site().caller().display()).toList());
    }

    @Test
    void versionIsInferredFromAFileNameOnlyWhenThereIsOnePlaceForIt() {
        assertEquals(List.of("a", "1"), Arrays.asList(FileNameCoordinates.infer("a-1.jar")));
        assertEquals(List.of("commons-io", "2.11.0"), Arrays.asList(FileNameCoordinates.infer("commons-io-2.11.0.jar")));
        assertNull(FileNameCoordinates.infer("a-1.zip"));
        assertNull(FileNameCoordinates.infer("plain.jar"));
        assertNull(FileNameCoordinates.infer("-1.0.jar"));
        assertNull(FileNameCoordinates.infer("-1-2.jar"));
        assertNull(FileNameCoordinates.infer("a-.jar"));
        assertNull(FileNameCoordinates.infer("log4j-1.2-api-2.20.0.jar"));
    }

    @Test
    void incompletePomAndExternalPackagesAreDescribedAsTheyAre() {
        ArchiveScan scan = new ArchiveScan(false, false, null,
                List.of(new PomCoordinates("META-INF/maven/g/a/pom.properties", "g", "a", "1"),
                        new PomCoordinates("META-INF/maven/g/b/pom.properties", "g", "b", null)),
                List.of(), Set.of(), 2, 2, false, false);

        List<Dependency> dependencies = new DependencyAnalyzer().dependencies(scan, false);

        assertEquals(List.of("a OBSERVED POM_PROPERTIES", "b UNKNOWN INCOMPLETE_POM_PROPERTIES"),
                dependencies.stream().map(d -> d.name() + " " + d.coordinatesStatus() + " " + d.coordinatesSource())
                        .toList());

        ClassInfo user = new ClassInfo(ENTRY, ClassOrigin.APPLICATION, null, "app.User", 61, 0, 1, List.of(), null,
                List.of(), null, null, List.of(), List.of(), List.of(),
                List.of("java.util.List", "jdk.internal.Unsafe", "org.lib.Thing", "Bare", "app.User"));
        List<ExternalPackage> packages = new DependencyAnalyzer().externalPackages(List.of(user),
                new ClassIndex(List.of(user)));

        assertEquals(List.of(":false", "java.util:true", "jdk.internal:true", "org.lib:false"),
                packages.stream().map(p -> p.name() + ":" + p.jdk()).toList());
        assertTrue(packages.stream().allMatch(p -> p.referencingClasses() == 1));
    }

    private static AnnotationInfo annotation(String typeName, Map<String, Object> values) {
        return new AnnotationInfo(typeName, "L" + typeName.replace('.', '/') + ";", true, values);
    }

    private static MethodInfo method(String name, AnnotationInfo... annotations) {
        return new MethodInfo(name, "()V", null, 1, List.of("public"), List.of(), List.of(annotations), true, 1,
                null);
    }

    private static ClassInfo type(String name, List<String> modifiers, String superName, List<MethodInfo> methods,
            AnnotationInfo... annotations) {
        return new ClassInfo(ENTRY, ClassOrigin.APPLICATION, null, name, 61, 0, 1, modifiers, superName, List.of(),
                null, null, List.of(annotations), List.of(), methods, List.of());
    }

    private static CallSite site(String entry, String className, int ordinal, String opcode, String owner,
            String name) {
        return new CallSite(new MethodId(entry, className, "run", "()V"), ordinal, null, opcode, owner, name, "()V",
                null);
    }

    private static CallEdge edge(CallSite site) {
        return new CallEdge(site, CallKind.DIRECT_REFERENCE, Resolution.EXTERNAL, null, null);
    }

    private List<Finding> endpoints(List<ClassInfo> classes, List<CallEdge> edges) {
        return new EndpointAnalyzer().analyze(classes, new ClassIndex(classes), edges, factory,
                new DiagnosticLog(100));
    }

    private List<String> endpointCodes(List<ClassInfo> classes, List<CallEdge> edges) {
        DiagnosticLog log = new DiagnosticLog(100);
        new EndpointAnalyzer().analyze(classes, new ClassIndex(classes), edges, factory, log);
        return log.sorted().stream().map(Diagnostic::code).toList();
    }
}
