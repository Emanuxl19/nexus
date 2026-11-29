package dev.nexus;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.nexus.bytecode.ClassFileParser;
import dev.nexus.bytecode.ParseBudget;
import dev.nexus.bytecode.ParsedClass;
import dev.nexus.bytecode.SqlFlowPass;
import dev.nexus.domain.ClassOrigin;
import dev.nexus.domain.SqlFlow;
import dev.nexus.domain.SqlFlow.FlowSource;
import dev.nexus.testing.Fixtures;
import java.util.List;
import org.junit.jupiter.api.Test;

/** A value stored into a field of the class by one method and sent to the database by another. */
class SqlFlowFieldTest {

    private static List<SqlFlow> flows() {
        ParsedClass parsed = new ClassFileParser().parse(Fixtures.classBytes("fixtures/sqlflow/FieldFlow"),
                "fixtures/sqlflow/FieldFlow.class", ClassOrigin.APPLICATION, null, s -> false,
                new ParseBudget(100_000, 100_000));
        ParsedClass done = SqlFlowPass.complete(List.of(parsed)).get(0);
        assertEquals(0, done.flowMethodsSkipped());
        return done.sqlFlows();
    }

    private static SqlFlow of(List<SqlFlow> flows, String method) {
        return flows.stream().filter(f -> f.method().name().equals(method)).findFirst().orElseThrow();
    }

    @Test
    void anExternalValueStoredInAFieldReachesTheDatabaseCallThatReadsIt() {
        List<SqlFlow> flows = flows();
        assertEquals(List.of("runsCopy", "runsEnvironment", "runsInput"),
                flows.stream().map(f -> f.method().name()).sorted().toList());
        FlowSource input = of(flows, "runsInput").sources().get(0);
        assertEquals(FlowSource.INPUT_API, input.kind());
        assertEquals("java.io.BufferedReader.readLine via field fromInput", input.detail());
        assertEquals(SqlFlow.CONCATENATION, of(flows, "runsInput").construction());
    }

    @Test
    void aStaticFieldAndAFieldCopiedFromAnotherFieldAreFollowed() {
        List<SqlFlow> flows = flows();
        assertEquals(FlowSource.ENVIRONMENT, of(flows, "runsEnvironment").sources().get(0).kind());
        assertEquals(FlowSource.INPUT_API, of(flows, "runsCopy").sources().get(0).kind());
    }

    @Test
    void copiesDeclaredBeforeTheWriterAreFoundByRepeatingTheRounds() {
        ParsedClass parsed = new ClassFileParser().parse(Fixtures.classBytes("fixtures/sqlflow/FieldChain"),
                "fixtures/sqlflow/FieldChain.class", ClassOrigin.APPLICATION, null, s -> false,
                new ParseBudget(100_000, 100_000));
        ParsedClass done = SqlFlowPass.complete(List.of(parsed)).get(0);
        assertEquals(List.of("runsF2"), done.sqlFlows().stream().map(f -> f.method().name()).toList());
        assertEquals(1, done.flowMethodsSkipped());
    }

    @Test
    void aConstantFieldAndAFieldSetOnlyFromAParameterAreNotReported() {
        List<SqlFlow> flows = flows();
        assertEquals(0, flows.stream().filter(f -> f.method().name().equals("runsConstant")).count());
        assertEquals(0, flows.stream().filter(f -> f.method().name().equals("runsParameterOnly")).count());
    }

    @Test
    void aFieldThatIsOnlyReadDoesNotInheritAnInputFromTheOperandStack() {
        ParsedClass parsed = new ClassFileParser().parse(Fixtures.classBytes("fixtures/sqlflow/FieldReads"),
                "fixtures/sqlflow/FieldReads.class", ClassOrigin.APPLICATION, null, s -> false,
                new ParseBudget(100_000, 100_000));
        assertEquals(List.of(), SqlFlowPass.complete(List.of(parsed)).get(0).sqlFlows());
    }
}
