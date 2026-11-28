package dev.nexus;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.nexus.bytecode.ClassFileParser;
import dev.nexus.bytecode.ParseBudget;
import dev.nexus.bytecode.ParsedClass;
import dev.nexus.bytecode.SqlFlowPass;
import dev.nexus.domain.ClassOrigin;
import dev.nexus.domain.SqlFlow;
import dev.nexus.domain.SqlFlow.FlowSource;
import dev.nexus.testing.Fixtures;
import java.util.List;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/** Hostile or unusual inputs of the SQL data-flow analysis: every limit must be reported, never silent. */
class SqlFlowLimitsTest {

    private static final String STATEMENT = "java/sql/Statement";
    private static final String SIGNATURE = "(Ljava/sql/Statement;Ljava/lang/String;)V";

    private static List<ParsedClass> complete(byte[] bytes) {
        ParsedClass parsed = new ClassFileParser().parse(bytes, "x/Gen.class", ClassOrigin.APPLICATION, null,
                s -> false, new ParseBudget(1_000_000, 1_000_000));
        return SqlFlowPass.complete(List.of(parsed));
    }

    private static int skipped(List<ParsedClass> classes) {
        return classes.stream().mapToInt(ParsedClass::flowMethodsSkipped).sum();
    }

    private static List<SqlFlow> flows(List<ParsedClass> classes) {
        return classes.stream().flatMap(p -> p.sqlFlows().stream()).toList();
    }

    private static void execute(MethodVisitor m) {
        m.visitMethodInsn(Opcodes.INVOKEINTERFACE, STATEMENT, "execute", "(Ljava/lang/String;)Z", true);
        m.visitInsn(Opcodes.POP);
    }

    private static byte[] classWith(int flags, Consumer<ClassWriter> methods) {
        ClassWriter writer = new ClassWriter(flags);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "x/Gen", null, "java/lang/Object", null);
        methods.accept(writer);
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static MethodVisitor method(ClassWriter writer, String name, String descriptor) {
        MethodVisitor m = writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, name, descriptor, null, null);
        m.visitCode();
        return m;
    }

    @Test
    void aChainOfThirtyHelpersIsFollowedToTheEnd() {
        byte[] bytes = classWith(ClassWriter.COMPUTE_MAXS, writer -> {
            for (int i = 0; i < 30; i++) {
                MethodVisitor m = method(writer, "c" + i, SIGNATURE);
                m.visitVarInsn(Opcodes.ALOAD, 0);
                m.visitVarInsn(Opcodes.ALOAD, 1);
                if (i < 29) {
                    m.visitMethodInsn(Opcodes.INVOKESTATIC, "x/Gen", "c" + (i + 1), SIGNATURE, false);
                } else {
                    execute(m);
                }
                m.visitInsn(Opcodes.RETURN);
                m.visitMaxs(0, 0);
                m.visitEnd();
            }
            MethodVisitor entry = method(writer, "entry", "(Ljava/sql/Statement;)V");
            entry.visitVarInsn(Opcodes.ALOAD, 0);
            entry.visitLdcInsn("X");
            entry.visitMethodInsn(Opcodes.INVOKESTATIC, "java/lang/System", "getenv",
                    "(Ljava/lang/String;)Ljava/lang/String;", false);
            entry.visitMethodInsn(Opcodes.INVOKESTATIC, "x/Gen", "c0", SIGNATURE, false);
            entry.visitInsn(Opcodes.RETURN);
            entry.visitMaxs(0, 0);
            entry.visitEnd();
        });
        List<SqlFlow> flows = flows(complete(bytes));
        assertEquals(1, flows.size());
        assertEquals("entry", flows.get(0).method().name());
        assertEquals(FlowSource.ENVIRONMENT, flows.get(0).sources().get(0).kind());
        assertTrue(flows.get(0).viaHelper());
    }

    @Test
    void aStringReturningMethodWithHugeFramesIsNotSummarisedAndIsCounted() {
        byte[] bytes = classWith(0, writer -> {
            MethodVisitor m = method(writer, "m", "()Ljava/lang/String;");
            m.visitLdcInsn("x");
            for (int i = 0; i < 1000; i++) {
                m.visitInsn(Opcodes.NOP);
            }
            m.visitInsn(Opcodes.ARETURN);
            m.visitMaxs(1, 65_000);
            m.visitEnd();
        });
        assertEquals(1, skipped(complete(bytes)));
    }

    @Test
    void aStringReturningChainDeeperThanTheLimitIsNotSummarisedAndIsCounted() {
        byte[] bytes = classWith(ClassWriter.COMPUTE_MAXS, writer -> {
            MethodVisitor m = method(writer, "m", "(Ljava/lang/String;)Ljava/lang/String;");
            m.visitVarInsn(Opcodes.ALOAD, 0);
            for (int i = 0; i < 60; i++) {
                m.visitLdcInsn("a");
                m.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/String", "concat",
                        "(Ljava/lang/String;)Ljava/lang/String;", false);
            }
            m.visitInsn(Opcodes.ARETURN);
            m.visitMaxs(0, 0);
            m.visitEnd();
        });
        assertEquals(1, skipped(complete(bytes)));
    }

    @Test
    void aMethodWithHugeFramesIsSkippedAndCounted() {
        byte[] bytes = classWith(0, writer -> {
            MethodVisitor m = method(writer, "m", SIGNATURE);
            m.visitVarInsn(Opcodes.ALOAD, 0);
            m.visitVarInsn(Opcodes.ALOAD, 1);
            execute(m);
            for (int i = 0; i < 1000; i++) {
                m.visitInsn(Opcodes.NOP);
            }
            m.visitInsn(Opcodes.RETURN);
            m.visitMaxs(2, 65_000);
            m.visitEnd();
        });
        List<ParsedClass> classes = complete(bytes);
        assertTrue(flows(classes).isEmpty());
        assertEquals(1, skipped(classes));
    }

    @Test
    void aMethodThatNeedsTooManyStepsIsSkippedAndCounted() {
        byte[] bytes = classWith(ClassWriter.COMPUTE_MAXS, writer -> {
            MethodVisitor m = method(writer, "m", SIGNATURE);
            m.visitTypeInsn(Opcodes.NEW, "java/lang/StringBuilder");
            m.visitInsn(Opcodes.DUP);
            m.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/StringBuilder", "<init>", "()V", false);
            m.visitVarInsn(Opcodes.ASTORE, 2);
            for (int i = 0; i < 1500; i++) {
                m.visitVarInsn(Opcodes.ALOAD, 2);
                m.visitLdcInsn("a");
                m.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/StringBuilder", "append",
                        "(Ljava/lang/String;)Ljava/lang/StringBuilder;", false);
                m.visitInsn(Opcodes.POP);
            }
            for (int i = 0; i < 1500; i++) {
                m.visitVarInsn(Opcodes.ALOAD, 0);
                m.visitVarInsn(Opcodes.ALOAD, 2);
                m.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/StringBuilder", "toString",
                        "()Ljava/lang/String;", false);
                execute(m);
            }
            m.visitInsn(Opcodes.RETURN);
            m.visitMaxs(0, 0);
            m.visitEnd();
        });
        assertEquals(1, skipped(complete(bytes)));
    }

    @Test
    void aClassWithTooManyTrackedCallsIsCountedAsSkipped() {
        byte[] bytes = classWith(ClassWriter.COMPUTE_MAXS, writer -> {
            for (int method = 0; method < 3; method++) {
                MethodVisitor m = method(writer, "m" + method, SIGNATURE);
                for (int i = 0; i < 8000; i++) {
                    m.visitVarInsn(Opcodes.ALOAD, 1);
                    m.visitMethodInsn(Opcodes.INVOKESTATIC, "x/Other", "f", "(Ljava/lang/String;)V", false);
                }
                m.visitInsn(Opcodes.RETURN);
                m.visitMaxs(0, 0);
                m.visitEnd();
            }
        });
        assertTrue(skipped(complete(bytes)) >= 1);
    }

    @Test
    void aMethodThatOnlyCallsItselfIsStillAnEntryPoint() {
        ParsedClass parsed = new ClassFileParser().parse(Fixtures.classBytes("fixtures/sqlflow/Recursive"),
                "Recursive.class", ClassOrigin.APPLICATION, null, s -> false, new ParseBudget(10_000, 10_000));
        List<SqlFlow> flows = flows(SqlFlowPass.complete(List.of(parsed)));
        assertEquals(1, flows.size());
        assertEquals("recurse", flows.get(0).method().name());
        assertEquals(FlowSource.PARAMETER, flows.get(0).sources().get(0).kind());
        assertTrue(!flows.get(0).viaHelper());
    }

    @Test
    void oneCallThatPassesTheSameValueTwiceIsReportedOnce() {
        ParsedClass parsed = new ClassFileParser().parse(Fixtures.classBytes("fixtures/sqlflow/TwoArgs"),
                "TwoArgs.class", ClassOrigin.APPLICATION, null, s -> false, new ParseBudget(10_000, 10_000));
        List<SqlFlow> flows = flows(SqlFlowPass.complete(List.of(parsed)));
        assertEquals(1, flows.size());
        assertEquals("entry", flows.get(0).method().name());
    }

    @Test
    void theRetentionFallbackCountsTheCrossClassWorkItLoses() {
        ParsedClass parsed = new ClassFileParser().parse(Fixtures.classBytes("fixtures/sqlflow/SinkHelper"),
                "SinkHelper.class", ClassOrigin.APPLICATION, null, s -> false, new ParseBudget(10_000, 10_000, 0));
        assertTrue(parsed.flowMethodsSkipped() >= 1);
    }
}
