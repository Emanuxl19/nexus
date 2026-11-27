package dev.nexus.analysis;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.nexus.domain.AnalysisOptions;
import dev.nexus.domain.AnalysisResult;
import dev.nexus.domain.ArtifactInfo;
import dev.nexus.domain.ArtifactLayout;
import dev.nexus.domain.CallEdge;
import dev.nexus.domain.CallGraph;
import dev.nexus.domain.CallSite;
import dev.nexus.domain.ClassInfo;
import dev.nexus.domain.ClassOrigin;
import dev.nexus.domain.Diagnostic;
import dev.nexus.domain.GraphNode;
import dev.nexus.domain.MethodId;
import dev.nexus.domain.MethodInfo;
import dev.nexus.infrastructure.DiagnosticLog;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;

/** Call references whose method is declared by a supertype of the symbolic owner, on hand-built class models. */
class TypeHierarchyTest {

    private static final String OBJECT = "java.lang.Object";
    private static final int PUBLIC = 0x0001;
    private static final int PRIVATE = 0x0002;
    private static final int PROTECTED = 0x0004;
    private static final int STATIC = 0x0008;
    private static final int INTERFACE = 0x0200;

    private final DiagnosticLog log = new DiagnosticLog(100);

    @Test
    void methodOfTheNearestSuperclassInTheArtifactIsTheTarget() {
        List<ClassInfo> classes = List.of(
                type("app.Top", OBJECT, method("run", PUBLIC), method("top", PROTECTED)),
                type("app.Middle", "app.Top", method("run", PUBLIC)),
                type("app.Leaf", "app.Middle"));

        assertEquals("VIRTUAL_REFERENCE DECLARED_ON_SUPERTYPE app.Middle app/Middle.class",
                resolve(classes, "INVOKEVIRTUAL", "app.Leaf", "run"));
        assertEquals("DIRECT_REFERENCE DECLARED_ON_SUPERTYPE app.Top app/Top.class",
                resolve(classes, "INVOKESPECIAL", "app.Middle", "top"));
        assertEquals("VIRTUAL_REFERENCE DECLARED_IN_ARTIFACT app.Middle app/Middle.class",
                resolve(classes, "INVOKEVIRTUAL", "app.Middle", "run"));
        assertEquals("UNRESOLVED NOT_DECLARED_ON_OWNER null null",
                resolve(classes, "INVOKEVIRTUAL", "app.Leaf", "absent"));
        assertEquals(List.of(), log.sorted());
    }

    @Test
    void methodsThatAreNotInheritedAreNotTargets() {
        List<ClassInfo> classes = List.of(
                type("app.Base", OBJECT, method("secret", PRIVATE), method("local", 0), method("<init>", PUBLIC),
                        method("shared", STATIC | PUBLIC)),
                type("app.Near", "app.Base"),
                type("other.Far", "app.Base"));

        assertEquals("UNRESOLVED NOT_DECLARED_ON_OWNER null null",
                resolve(classes, "INVOKEVIRTUAL", "app.Near", "secret"));
        assertEquals("UNRESOLVED NOT_DECLARED_ON_OWNER null null",
                resolve(classes, "INVOKESPECIAL", "app.Near", "<init>"));
        assertEquals("VIRTUAL_REFERENCE DECLARED_ON_SUPERTYPE app.Base app/Base.class",
                resolve(classes, "INVOKEVIRTUAL", "app.Near", "local"));
        assertEquals("UNRESOLVED NOT_DECLARED_ON_OWNER null null",
                resolve(classes, "INVOKEVIRTUAL", "other.Far", "local"));
        assertEquals("DIRECT_REFERENCE DECLARED_ON_SUPERTYPE app.Base app/Base.class",
                resolve(classes, "INVOKESTATIC", "other.Far", "shared"));
    }

    @Test
    void superclassOutsideTheArtifactStopsTheSearchBecauseItMayDeclareTheMethod() {
        List<ClassInfo> classes = List.of(
                iface("app.Api", List.of(), method("run", PUBLIC)),
                type("app.Impl", "ext.Framework", List.of("app.Api")));

        assertEquals("UNRESOLVED NOT_DECLARED_ON_OWNER null null",
                resolve(classes, "INVOKEVIRTUAL", "app.Impl", "run"));
    }

    @Test
    void interfaceMethodIsTheTargetWhenTheSuperclassesEndAtObject() {
        List<ClassInfo> classes = List.of(
                iface("app.Api", List.of("ext.Marker"), method("run", PUBLIC), method("helper", STATIC | PUBLIC),
                        method("hidden", PRIVATE), method("toString", PUBLIC)),
                iface("app.SubApi", List.of("app.Api")),
                type("app.Base", OBJECT, List.of("app.SubApi")),
                type("app.Impl", "app.Base"));

        assertEquals("VIRTUAL_REFERENCE DECLARED_ON_SUPERTYPE app.Api app/Api.class",
                resolve(classes, "INVOKEVIRTUAL", "app.Impl", "run"));
        assertEquals("INTERFACE_REFERENCE DECLARED_ON_SUPERTYPE app.Api app/Api.class",
                resolve(classes, "INVOKEINTERFACE", "app.SubApi", "run"));
        assertEquals("UNRESOLVED NOT_DECLARED_ON_OWNER null null",
                resolve(classes, "INVOKESTATIC", "app.Impl", "helper"));
        assertEquals("UNRESOLVED NOT_DECLARED_ON_OWNER null null",
                resolve(classes, "INVOKEVIRTUAL", "app.Impl", "hidden"));
    }

    @Test
    void methodsOfObjectAreNeverAttributedToAnInterfaceThatRedeclaresThem() {
        MethodInfo toStringMethod = new MethodInfo("toString", "()Ljava/lang/String;", null, PUBLIC,
                List.of("public"), List.of(), List.of(), false, 0, null);
        List<ClassInfo> classes = List.of(
                iface("app.Api", List.of(), toStringMethod),
                type("app.Impl", OBJECT, List.of("app.Api")));
        CallSite site = new CallSite(new MethodId("x.class", "app.X", "m", "()V"), 0, null, "INVOKEVIRTUAL",
                "app.Impl", "toString", "()Ljava/lang/String;", null);

        CallEdge edge = new CallReferenceAnalyzer().analyze(List.of(site), new ClassIndex(classes), log).get(0);

        assertEquals("UNRESOLVED NOT_DECLARED_ON_OWNER null null", describe(edge));
    }

    @Test
    void superclassMethodWinsOverAnInterfaceMethod() {
        List<ClassInfo> classes = List.of(
                iface("app.Api", List.of(), method("run", PUBLIC)),
                type("app.Base", OBJECT, method("run", PUBLIC)),
                type("app.Impl", "app.Base", List.of("app.Api")));

        assertEquals("VIRTUAL_REFERENCE DECLARED_ON_SUPERTYPE app.Base app/Base.class",
                resolve(classes, "INVOKEVIRTUAL", "app.Impl", "run"));
    }

    @Test
    void theMostSpecificInterfaceIsChosenAndUnrelatedOnesAreAmbiguous() {
        List<ClassInfo> classes = List.of(
                iface("app.General", List.of(), method("run", PUBLIC), method("stop", PUBLIC)),
                iface("app.Specific", List.of("app.General"), method("run", PUBLIC)),
                iface("app.Other", List.of(), method("stop", PUBLIC)),
                type("app.Impl", OBJECT, List.of("app.General", "app.Specific", "app.Other")));

        assertEquals("VIRTUAL_REFERENCE DECLARED_ON_SUPERTYPE app.Specific app/Specific.class",
                resolve(classes, "INVOKEVIRTUAL", "app.Impl", "run"));
        assertEquals("UNRESOLVED AMBIGUOUS_SUPERTYPE null null",
                resolve(classes, "INVOKEVIRTUAL", "app.Impl", "stop"));
    }

    @Test
    void supertypeDefinedTwiceIsAmbiguousUnlessTheMethodIsFoundBeforeIt() {
        List<ClassInfo> classes = List.of(
                type("app.Twin", OBJECT, method("late", PUBLIC)),
                type("app.Twin", OBJECT, method("late", PUBLIC)),
                type("app.Middle", "app.Twin", method("early", PUBLIC)),
                type("app.Leaf", "app.Middle"),
                iface("app.Dup", List.of(), method("run", PUBLIC)),
                iface("app.Dup", List.of(), method("run", PUBLIC)),
                type("app.Impl", OBJECT, List.of("app.Dup")));

        assertEquals("VIRTUAL_REFERENCE DECLARED_ON_SUPERTYPE app.Middle app/Middle.class",
                resolve(classes, "INVOKEVIRTUAL", "app.Leaf", "early"));
        assertEquals("UNRESOLVED AMBIGUOUS_SUPERTYPE null null",
                resolve(classes, "INVOKEVIRTUAL", "app.Leaf", "late"));
        assertEquals("UNRESOLVED AMBIGUOUS_SUPERTYPE null null",
                resolve(classes, "INVOKEVIRTUAL", "app.Impl", "run"));
    }

    @Test
    void cyclicHierarchiesEndTheSearchWithoutATarget() {
        List<ClassInfo> classes = List.of(
                type("app.A", "app.B"),
                type("app.B", "app.A"),
                type("app.Self", "app.Self"),
                iface("app.I", List.of("app.J")),
                iface("app.J", List.of("app.I"), method("run", PUBLIC)),
                type("app.Impl", OBJECT, List.of("app.I")));

        assertEquals("UNRESOLVED NOT_DECLARED_ON_OWNER null null",
                resolve(classes, "INVOKEVIRTUAL", "app.A", "run"));
        assertEquals("UNRESOLVED NOT_DECLARED_ON_OWNER null null",
                resolve(classes, "INVOKEVIRTUAL", "app.Self", "run"));
        assertEquals("VIRTUAL_REFERENCE DECLARED_ON_SUPERTYPE app.J app/J.class",
                resolve(classes, "INVOKEVIRTUAL", "app.Impl", "run"));
    }

    @Test
    void aClassListedAsInterfaceIsIgnored() {
        List<ClassInfo> classes = List.of(
                type("app.NotAnInterface", OBJECT, method("run", PUBLIC)),
                type("app.Impl", OBJECT, List.of("app.NotAnInterface")));

        assertEquals("UNRESOLVED NOT_DECLARED_ON_OWNER null null",
                resolve(classes, "INVOKEVIRTUAL", "app.Impl", "run"));
    }

    @Test
    void searchStopsAtTheSupertypeLimitAndSaysSo() {
        int limit = TypeHierarchy.MAX_SUPERTYPES;
        List<ClassInfo> classes = new ArrayList<>();
        classes.add(type("app.C0", "app.C1"));
        for (int level = 1; level <= limit + 1; level++) {
            String superName = level == limit + 1 ? OBJECT : "app.C" + (level + 1);
            classes.add(type("app.C" + level, superName, method("at" + level, PUBLIC)));
        }
        ClassIndex index = new ClassIndex(classes);
        List<CallSite> sites = List.of(site(0, "INVOKEVIRTUAL", "app.C0", "at" + limit),
                site(1, "INVOKEVIRTUAL", "app.C0", "at" + (limit + 1)),
                site(2, "INVOKEVIRTUAL", "app.C0", "nowhere"));

        List<CallEdge> edges = new CallReferenceAnalyzer().analyze(sites, index, log);

        assertEquals("VIRTUAL_REFERENCE DECLARED_ON_SUPERTYPE app.C" + limit + " app/C" + limit + ".class",
                describe(edges.get(0)));
        assertEquals("UNRESOLVED NOT_DECLARED_ON_OWNER null null", describe(edges.get(1)));
        assertEquals("UNRESOLVED NOT_DECLARED_ON_OWNER null null", describe(edges.get(2)));
        assertEquals(List.of("ERROR HIERARCHY_SEARCH_LIMITED 2 call references stayed unresolved because the"
                + " search stopped after " + limit + " supertypes of their owner"),
                log.sorted().stream().map(d -> d.severity() + " " + d.code() + " " + d.message()).toList());
    }

    @Test
    void interfacesCountTowardsTheSupertypeLimit() {
        int limit = TypeHierarchy.MAX_SUPERTYPES;
        List<ClassInfo> classes = new ArrayList<>();
        List<String> names = new ArrayList<>();
        for (int number = 1; number <= limit + 1; number++) {
            names.add("app.I" + number);
            classes.add(iface("app.I" + number, List.of(), method("at" + number, PUBLIC)));
        }
        classes.add(type("app.Impl", OBJECT, names));
        ClassIndex index = new ClassIndex(classes);

        List<CallEdge> edges = new CallReferenceAnalyzer().analyze(List.of(
                site(0, "INVOKEVIRTUAL", "app.Impl", "at" + limit),
                site(1, "INVOKEVIRTUAL", "app.Impl", "at" + (limit + 1))), index, log);

        assertEquals("VIRTUAL_REFERENCE DECLARED_ON_SUPERTYPE app.I" + limit + " app/I" + limit + ".class",
                describe(edges.get(0)));
        assertEquals("UNRESOLVED NOT_DECLARED_ON_OWNER null null", describe(edges.get(1)));
        assertEquals(List.of("HIERARCHY_SEARCH_LIMITED"), log.sorted().stream().map(Diagnostic::code).toList());
    }

    @Test
    void graphEdgePointsToTheMethodNodeOfTheDeclaringSupertype() {
        List<ClassInfo> classes = List.of(
                type("app.Base", OBJECT, method("run", PUBLIC)),
                type("app.Leaf", "app.Base", method("call", PUBLIC)));
        CallSite site = new CallSite(new MethodId("app/Leaf.class", "app.Leaf", "call", "()V"), 0, null,
                "INVOKEVIRTUAL", "app.Leaf", "run", "()V", null);
        List<CallEdge> edges = new CallReferenceAnalyzer().analyze(List.of(site), new ClassIndex(classes), log);
        AnalysisResult result = new AnalysisResult(AnalysisResult.SCHEMA_VERSION,
                new ArtifactInfo("a.jar", "ab".repeat(32), 1L, ArtifactLayout.PLAIN_JAR, new TreeMap<>(), false),
                AnalysisOptions.defaults(), classes, edges, List.of(), List.of(), List.of(), List.of(), List.of(),
                false);

        CallGraph graph = new CallGraphBuilder().build(result);

        assertEquals(2, graph.nodes().size());
        assertTrue(graph.nodes().stream().allMatch(node -> node.kind().equals(GraphNode.METHOD)));
        String target = graph.edges().get(0).target();
        GraphNode node = graph.nodes().stream().filter(n -> n.id().equals(target)).findFirst().orElseThrow();
        assertEquals("app.Base#run()V", node.label());
        assertEquals("app/Base.class", node.entry());
        assertFalse(graph.edges().get(0).source().equals(target));
    }

    private String resolve(List<ClassInfo> classes, String opcode, String owner, String name) {
        List<CallEdge> edges = new CallReferenceAnalyzer().analyze(List.of(site(0, opcode, owner, name)),
                new ClassIndex(classes), log);
        return describe(edges.get(0));
    }

    private static String describe(CallEdge edge) {
        String prefix = edge.kind() + " " + edge.resolution() + " ";
        return prefix + edge.declaringClass() + " " + edge.targetEntry();
    }

    private static CallSite site(int ordinal, String opcode, String owner, String name) {
        return new CallSite(new MethodId("x.class", "app.X", "m", "()V"), ordinal, null, opcode, owner, name, "()V",
                null);
    }

    private static MethodInfo method(String name, int access) {
        return new MethodInfo(name, "()V", null, access, List.of(), List.of(), List.of(), true, 1, null);
    }

    private static ClassInfo type(String name, String superName, MethodInfo... methods) {
        return type(name, superName, List.of(), methods);
    }

    private static ClassInfo type(String name, String superName, List<String> interfaces, MethodInfo... methods) {
        return info(name, PUBLIC, superName, interfaces, methods);
    }

    private static ClassInfo iface(String name, List<String> interfaces, MethodInfo... methods) {
        return info(name, PUBLIC | INTERFACE, OBJECT, interfaces, methods);
    }

    private static ClassInfo info(String name, int access, String superName, List<String> interfaces,
            MethodInfo... methods) {
        return new ClassInfo(name.replace('.', '/') + ".class", ClassOrigin.APPLICATION, null, name, 61, 0, access,
                List.of(), superName, interfaces, null, null, List.of(), List.of(), List.of(methods), List.of());
    }
}
