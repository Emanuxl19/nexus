package dev.nexus;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.nexus.analysis.CallGraphBuilder;
import dev.nexus.domain.AnalysisResult;
import dev.nexus.domain.CallEdge;
import dev.nexus.domain.CallGraph;
import dev.nexus.domain.CallKind;
import dev.nexus.domain.GraphEdge;
import dev.nexus.domain.GraphNode;
import dev.nexus.domain.Resolution;
import dev.nexus.testing.Fixtures;
import dev.nexus.testing.JarBuilder;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CallReferenceTest {

    @TempDir
    Path temp;

    @Test
    void t08_eachInvocationInstructionIsClassifiedWithoutClaimingARuntimeTarget() {
        AnalysisResult result = analyzeCallKinds();

        CallEdge staticCall = only(result, "staticCall");
        assertEquals("INVOKESTATIC", staticCall.site().opcode());
        assertEquals(CallKind.DIRECT_REFERENCE, staticCall.kind());
        assertEquals(Resolution.DECLARED_IN_ARTIFACT, staticCall.resolution());
        assertEquals("CallKinds.class", staticCall.targetEntry());
        assertEquals("fixtures.calls.CallKinds", staticCall.site().owner());
        assertEquals("helper", staticCall.site().name());
        assertEquals("()I", staticCall.site().descriptor());
        assertEquals(0, staticCall.site().instructionOrdinal());
        assertNotNull(staticCall.site().sourceLine());

        CallEdge specialCall = only(result, "specialCall");
        assertEquals("INVOKESPECIAL", specialCall.site().opcode());
        assertEquals(CallKind.DIRECT_REFERENCE, specialCall.kind());
        assertEquals(Resolution.EXTERNAL, specialCall.resolution());
        assertEquals("java.lang.StringBuilder", specialCall.site().owner());
        assertEquals("<init>", specialCall.site().name());
        assertNull(specialCall.targetEntry());

        CallEdge virtualCall = only(result, "virtualCall");
        assertEquals("INVOKEVIRTUAL", virtualCall.site().opcode());
        assertEquals(CallKind.VIRTUAL_REFERENCE, virtualCall.kind());
        assertEquals(Resolution.EXTERNAL, virtualCall.resolution());

        CallEdge interfaceCall = only(result, "interfaceCall");
        assertEquals("INVOKEINTERFACE", interfaceCall.site().opcode());
        assertEquals(CallKind.INTERFACE_REFERENCE, interfaceCall.kind());
        assertEquals("java.lang.Runnable", interfaceCall.site().owner());

        CallEdge lambda = only(result, "lambdaCall");
        assertEquals("INVOKEDYNAMIC", lambda.site().opcode());
        assertEquals(CallKind.DYNAMIC_SITE, lambda.kind());
        assertEquals(Resolution.NOT_APPLICABLE, lambda.resolution());
        assertNull(lambda.site().owner());
        assertNull(lambda.targetEntry());
        assertEquals("java.lang.invoke.LambdaMetafactory", lambda.site().bootstrap().owner());
        assertEquals("metafactory", lambda.site().bootstrap().name());
        assertEquals(1, lambda.site().bootstrap().methodHandles().size());
        assertTrue(lambda.site().bootstrap().methodHandles().get(0).startsWith("fixtures.calls.CallKinds#lambda$"));
    }

    @Test
    void t08_targetNotDeclaredOnItsSymbolicOwnerStaysUnresolved() {
        CallEdge inherited = only(analyzeCallKinds(), "inheritedCall");

        assertEquals("inherited", inherited.site().name());
        assertEquals("fixtures.calls.CallKinds", inherited.site().owner());
        assertEquals(CallKind.UNRESOLVED, inherited.kind());
        assertEquals(Resolution.NOT_DECLARED_ON_OWNER, inherited.resolution());
        assertNull(inherited.targetEntry());
    }

    @Test
    void inheritedMethodIsFoundOnTheSuperclassWhenBothAreInTheArtifact() {
        byte[] jar = new JarBuilder().manifest().fixtureClass("", Fixtures.CALL_KINDS)
                .fixtureClass("", "fixtures/calls/BaseKinds").build();
        AnalysisResult result = Fixtures.analyze(Fixtures.write(temp, "kinds.jar", jar));

        CallEdge inherited = only(result, "inheritedCall");
        assertEquals(CallKind.VIRTUAL_REFERENCE, inherited.kind());
        assertEquals(Resolution.DECLARED_ON_SUPERTYPE, inherited.resolution());
        assertEquals("fixtures.calls.CallKinds", inherited.site().owner());
        assertEquals("fixtures.calls.BaseKinds", inherited.declaringClass());
        assertEquals("fixtures/calls/BaseKinds.class", inherited.targetEntry());
        assertFalse(result.partial());
    }

    @Test
    void t08_graphHasOneEdgePerCallSiteAndExplicitExternalAndDynamicNodes() {
        AnalysisResult result = analyzeCallKinds();
        CallGraph graph = new CallGraphBuilder().build(result);

        assertEquals(result.callEdges().size(), graph.edges().size());
        Set<String> nodeIds = graph.nodes().stream().map(GraphNode::id).collect(Collectors.toSet());
        assertEquals(graph.nodes().size(), nodeIds.size());
        for (GraphEdge edge : graph.edges()) {
            assertTrue(nodeIds.contains(edge.source()));
            assertTrue(nodeIds.contains(edge.target()));
        }
        Set<String> kinds = graph.nodes().stream().map(GraphNode::kind).collect(Collectors.toSet());
        assertEquals(Set.of(GraphNode.METHOD, GraphNode.EXTERNAL_METHOD, GraphNode.UNRESOLVED_METHOD,
                GraphNode.DYNAMIC_SITE), kinds);
        long declared = result.classes().get(0).methods().size();
        assertEquals(declared, graph.nodes().stream().filter(n -> n.kind().equals(GraphNode.METHOD)).count());
        assertEquals(new CallGraphBuilder().build(analyzeCallKinds()), graph);
    }

    private AnalysisResult analyzeCallKinds() {
        return Fixtures.analyze(Fixtures.write(temp, "CallKinds.class", Fixtures.classBytes(Fixtures.CALL_KINDS)));
    }

    private static CallEdge only(AnalysisResult result, String callerMethod) {
        List<CallEdge> edges = result.callEdges().stream()
                .filter(e -> e.site().caller().name().equals(callerMethod)).toList();
        assertEquals(1, edges.size(), "call sites in " + callerMethod);
        return edges.get(0);
    }
}
