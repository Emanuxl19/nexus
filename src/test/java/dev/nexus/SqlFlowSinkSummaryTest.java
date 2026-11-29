package dev.nexus;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.nexus.bytecode.ClassFileParser;
import dev.nexus.bytecode.ParseBudget;
import dev.nexus.bytecode.ParsedClass;
import dev.nexus.bytecode.SqlFlowPass;
import dev.nexus.domain.ClassOrigin;
import dev.nexus.domain.SqlFlow;
import dev.nexus.domain.SqlFlow.FlowSource;
import dev.nexus.testing.Fixtures;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** A finding is reported where the value is untrusted, not in the helper that merely receives a parameter. */
class SqlFlowSinkSummaryTest {

    private static List<SqlFlow> flows(ParseBudget budget, String... classes) {
        List<ParsedClass> parsed = new ArrayList<>();
        for (String name : classes) {
            parsed.add(new ClassFileParser().parse(Fixtures.classBytes(name), name + ".class",
                    ClassOrigin.APPLICATION, null, s -> false, budget));
        }
        return SqlFlowPass.complete(parsed).stream().flatMap(p -> p.sqlFlows().stream()).toList();
    }

    private static List<SqlFlow> flows(String... classes) {
        return flows(new ParseBudget(100_000, 100_000), classes);
    }

    private static List<String> methods(List<SqlFlow> flows) {
        return flows.stream().map(f -> f.method().name()).sorted().toList();
    }

    private static SqlFlow of(List<SqlFlow> flows, String method) {
        return flows.stream().filter(f -> f.method().name().equals(method)).findFirst().orElseThrow();
    }

    @Test
    void theFindingMovesToTheCallThatPassesAnUntrustedValue() {
        List<SqlFlow> flows = flows("fixtures/sqlflow/SinkCallers", "fixtures/sqlflow/SinkHelper");
        assertEquals(List.of("callsMixed", "directEnvironment", "fromDatabase", "fromEnvironment", "mixed",
                "passesParameter", "viaRelay"), methods(flows));
        assertEquals(List.of(FlowSource.ENVIRONMENT), of(flows, "mixed").sources().stream().map(FlowSource::kind).toList());
        assertTrue(of(flows, "passesParameter").viaHelper());
        assertEquals("run", of(flows, "passesParameter").sinkName());
        assertEquals("relay", of(flows, "viaRelay").sinkName());
        assertFalse(of(flows, "directEnvironment").viaHelper());
    }

    @Test
    void sourcesCarryTheirKind() {
        List<SqlFlow> flows = flows("fixtures/sqlflow/SinkCallers", "fixtures/sqlflow/SinkHelper");
        assertEquals(FlowSource.ENVIRONMENT, of(flows, "fromEnvironment").sources().get(0).kind());
        assertEquals("java.lang.System.getenv", of(flows, "fromEnvironment").sources().get(0).detail());
        assertEquals(FlowSource.DATABASE, of(flows, "fromDatabase").sources().get(0).kind());
        assertEquals(FlowSource.ENVIRONMENT, of(flows, "directEnvironment").sources().get(0).kind());
        assertEquals(FlowSource.PARAMETER, of(flows, "viaRelay").sources().get(0).kind());
    }

    @Test
    void aHelperIsReportedOnItsOwnOnlyWhenNothingInTheArtifactCallsIt() {
        List<SqlFlow> flows = flows("fixtures/sqlflow/SinkHelper");
        assertEquals(List.of("mixed", "relay"), methods(flows));
        assertTrue(of(flows, "relay").viaHelper());
        assertEquals("run", of(flows, "relay").sinkName());
    }

    @Test
    void theConstructionOfAHelperFindingFollowsHowTheArgumentIsBuilt() {
        List<SqlFlow> flows = flows("fixtures/sqlflow/SinkCallers", "fixtures/sqlflow/SinkHelper");
        assertEquals(SqlFlow.DIRECT, of(flows, "passesParameter").construction());
        assertEquals(SqlFlow.CONCATENATION, of(flows, "fromEnvironment").construction());
    }

    @Test
    void whenTheRetentionCapIsReachedOnlyDirectFlowsInsideAMethodSurvive() {
        List<SqlFlow> flows = flows(new ParseBudget(100_000, 100_000, 0), "fixtures/sqlflow/SinkCallers",
                "fixtures/sqlflow/SinkHelper");
        assertEquals(List.of("directEnvironment", "mixed"), methods(flows));
    }
}
