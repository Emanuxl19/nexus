package dev.nexus;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.nexus.bytecode.ClassFileParser;
import dev.nexus.bytecode.ParseBudget;
import dev.nexus.bytecode.ParsedClass;
import dev.nexus.bytecode.SqlFlowPass;
import dev.nexus.domain.ClassOrigin;
import dev.nexus.domain.SqlFlow;
import dev.nexus.testing.Fixtures;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/** A returned value is followed through several helper levels, and a field written from a helper is followed too. */
class SqlFlowDeepSummaryTest {

    private static ParsedClass chain() {
        ParsedClass parsed = new ClassFileParser().parse(Fixtures.classBytes("fixtures/sqlflow/ReturnChain"),
                "fixtures/sqlflow/ReturnChain.class", ClassOrigin.APPLICATION, null, s -> false,
                new ParseBudget(100_000, 100_000));
        return SqlFlowPass.complete(List.of(parsed)).get(0);
    }

    private static List<String> flagged(ParsedClass done) {
        return done.sqlFlows().stream().map(SqlFlow::method).map(m -> m.name()).sorted().toList();
    }

    @Test
    void aReturnedValueIsFollowedThroughSeveralHelperLevels() {
        List<String> flagged = flagged(chain());
        assertEquals(true, flagged.contains("runsLevel3"));
        assertEquals(true, flagged.contains("runsLevel4"));
    }

    @Test
    void theNumberOfLevelsIsBoundedAndTheLimitIsReported() {
        ParsedClass done = chain();
        assertEquals(false, flagged(done).contains("runsLevel5"));
        assertEquals(1, done.flowMethodsSkipped());
    }

    @Test
    void aFieldWrittenFromAReturnSummaryIsFollowed() {
        assertEquals(true, flagged(chain()).contains("runsStored"));
    }

    @Test
    void aParameterIsPassedOnThroughFourLevelsWithoutAWarningWhenTheChainEndsInTime() {
        ParsedClass parsed = new ClassFileParser().parse(Fixtures.classBytes("fixtures/sqlflow/ParamChain"),
                "fixtures/sqlflow/ParamChain.class", ClassOrigin.APPLICATION, null, s -> false,
                new ParseBudget(100_000, 100_000));
        ParsedClass done = SqlFlowPass.complete(List.of(parsed)).get(0);
        assertEquals(List.of("runs"), flagged(done));
        assertEquals("parameter 1 java.lang.String", done.sqlFlows().get(0).sources().get(0).detail());
        assertEquals(0, done.flowMethodsSkipped());
    }

    @Test
    void aMethodThatBecomesTooDeepOnceSummariesAreKnownIsReported() {
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "x/Nest", null, "java/lang/Object", null);
        MethodVisitor id = writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "id",
                "(Ljava/lang/String;)Ljava/lang/String;", null, null);
        id.visitCode();
        id.visitVarInsn(Opcodes.ALOAD, 0);
        id.visitInsn(Opcodes.ARETURN);
        id.visitMaxs(0, 0);
        id.visitEnd();
        MethodVisitor deep = writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "deep",
                "(Ljava/lang/String;)Ljava/lang/String;", null, null);
        deep.visitCode();
        deep.visitVarInsn(Opcodes.ALOAD, 0);
        for (int i = 0; i < 60; i++) {
            deep.visitMethodInsn(Opcodes.INVOKESTATIC, "x/Nest", "id", "(Ljava/lang/String;)Ljava/lang/String;",
                    false);
        }
        deep.visitInsn(Opcodes.ARETURN);
        deep.visitMaxs(0, 0);
        deep.visitEnd();
        writer.visitEnd();
        ParsedClass parsed = new ClassFileParser().parse(writer.toByteArray(), "x/Nest.class",
                ClassOrigin.APPLICATION, null, s -> false, new ParseBudget(100_000, 100_000));
        assertEquals(true, SqlFlowPass.complete(List.of(parsed)).get(0).flowMethodsSkipped() >= 1);
    }

    private static ParsedClass growing() {
        ParsedClass parsed = new ClassFileParser().parse(Fixtures.classBytes("fixtures/sqlflow/GrowingSummary"),
                "fixtures/sqlflow/GrowingSummary.class", ClassOrigin.APPLICATION, null, s -> false,
                new ParseBudget(100_000, 100_000));
        return SqlFlowPass.complete(List.of(parsed)).get(0);
    }

    @Test
    void aSummaryThatAlreadyExistsGainsTheInputAndKeepsItsParameters() {
        ParsedClass done = growing();
        List<SqlFlow> mixed = done.sqlFlows().stream().filter(f -> f.method().name().equals("runsMixed")).toList();
        assertEquals(1, mixed.size());
        assertEquals("INPUT_API", mixed.get(0).sources().get(0).kind());
        List<SqlFlow> withParameter = done.sqlFlows().stream()
                .filter(f -> f.method().name().equals("runsMixedWithParameter")).toList();
        assertEquals(1, withParameter.size());
        assertEquals(List.of("INPUT_API", "PARAMETER"),
                withParameter.get(0).sources().stream().map(s -> s.kind()).sorted().toList());
    }

    @Test
    void aBranchDecidedByConstantsDoesNotCarryTheInputIntoTheDeeperSummary() {
        assertEquals(false, flagged(growing()).contains("runsDeadBranch"));
    }
}
