package dev.nexus;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.nexus.bytecode.ClassFileParser;
import dev.nexus.bytecode.ParseBudget;
import dev.nexus.bytecode.ParsedClass;
import dev.nexus.domain.ClassOrigin;
import dev.nexus.domain.SqlFlow;
import dev.nexus.testing.Fixtures;
import java.util.List;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/** Constructs, limits and malformed input of the SQL data-flow scanner. */
class SqlFlowVariantsTest {

    private static ParsedClass parse(byte[] bytes) {
        return dev.nexus.bytecode.SqlFlowPass.complete(List.of(new ClassFileParser().parse(bytes, "x/Gen.class", ClassOrigin.APPLICATION, null, s -> false,
                new ParseBudget(1_000_000, 1_000_000)))).get(0);
    }

    private static List<String> flowMethods(ParsedClass parsed) {
        return parsed.sqlFlows().stream().map(f -> f.method().name()).sorted().toList();
    }

    private static SqlFlow flow(ParsedClass parsed, String method) {
        return parsed.sqlFlows().stream().filter(f -> f.method().name().equals(method)).findFirst().orElseThrow();
    }

    private static List<String> details(SqlFlow flow) {
        return flow.sources().stream().map(SqlFlow.FlowSource::detail).toList();
    }

    /** A static method m(Statement, String) whose body is written by the caller; RETURN is appended. */
    private static byte[] generated(Consumer<MethodVisitor> body) {
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "x/Gen", null, "java/lang/Object", null);
        MethodVisitor m = writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "m",
                "(Ljava/sql/Statement;Ljava/lang/String;)V", null, null);
        m.visitCode();
        body.accept(m);
        m.visitInsn(Opcodes.RETURN);
        m.visitMaxs(0, 0);
        m.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static void execute(MethodVisitor m) {
        m.visitMethodInsn(Opcodes.INVOKEINTERFACE, "java/sql/Statement", "execute", "(Ljava/lang/String;)Z", true);
        m.visitInsn(Opcodes.POP);
    }

    @Test
    void variantsAreReportedOrIgnoredAsExpected() {
        ParsedClass parsed = parse(Fixtures.classBytes("fixtures/sqlflow/QueryVariants"));
        assertEquals(new java.util.TreeSet<>(List.of("arrayElement", "branches", "constantFalseBranch", "constantInLoop",
                "dividedByZero", "formatMixed", "fromScanner", "longFragment", "looped", "manyFragments",
                "reassignedParameter", "staticFieldCondition", "foldsUnknown", "usesThis", "viaBufferInsertAndInit", "viaChainedBuilder", "viaCharAndObject",
                "viaConcatAndTrim", "viaConcatOnly", "viaContainers", "viaTrimOnly", "viaUrlDecoder",
                "wideParameters")), new java.util.TreeSet<>(flowMethods(parsed)));
        assertEquals(0, parsed.flowMethodsSkipped());
    }

    @Test
    void parametersAreNumberedAcrossWideTypesAndEveryUntrustedPieceIsListed() {
        ParsedClass parsed = parse(Fixtures.classBytes("fixtures/sqlflow/QueryVariants"));
        assertEquals(List.of("parameter 3 java.lang.String"), details(flow(parsed, "wideParameters")));
        assertEquals(2, flow(parsed, "viaBufferInsertAndInit").sources().size());
        assertEquals(List.of("parameter 1 char", "parameter 2 java.lang.Object"),
                details(flow(parsed, "viaCharAndObject")));
        assertEquals(List.of("java.util.Scanner.nextLine"), details(flow(parsed, "fromScanner")));
        assertEquals(SqlFlow.CONCATENATION, flow(parsed, "viaConcatAndTrim").construction());
    }

    @Test
    void evidenceKeepsItsInstructionPositionAfterBranchesAreRemoved() {
        ParsedClass parsed = parse(Fixtures.classBytes("fixtures/sqlflow/QueryVariants"));
        SqlFlow flow = flow(parsed, "constantFalseBranch");
        int ordinal = parsed.callSites().stream()
                .filter(c -> c.caller().name().equals("constantFalseBranch") && c.name().equals("execute"))
                .findFirst().orElseThrow().instructionOrdinal();
        assertEquals(ordinal, flow.instructionOrdinal());
    }

    @Test
    void aSinkInDeadCodeIsIgnored() {
        ParsedClass parsed = parse(generated(m -> {
            Label end = new Label();
            m.visitJumpInsn(Opcodes.GOTO, end);
            m.visitVarInsn(Opcodes.ALOAD, 0);
            m.visitVarInsn(Opcodes.ALOAD, 1);
            execute(m);
            m.visitLabel(end);
        }));
        assertTrue(parsed.sqlFlows().isEmpty());
        assertEquals(0, parsed.flowMethodsSkipped());
    }

    @Test
    void aChainDeeperThanTheLimitCountsTheMethodAsSkipped() {
        ParsedClass parsed = parse(generated(m -> {
            m.visitVarInsn(Opcodes.ALOAD, 0);
            m.visitVarInsn(Opcodes.ALOAD, 1);
            for (int i = 0; i < 60; i++) {
                m.visitLdcInsn("a");
                m.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/String", "concat",
                        "(Ljava/lang/String;)Ljava/lang/String;", false);
            }
            execute(m);
        }));
        assertTrue(parsed.sqlFlows().isEmpty());
        assertEquals(1, parsed.flowMethodsSkipped());
    }

    @Test
    void aBuilderChainDeeperThanTheLimitCountsTheMethodAsSkipped() {
        ParsedClass parsed = parse(generated(m -> {
            m.visitVarInsn(Opcodes.ALOAD, 0);
            m.visitTypeInsn(Opcodes.NEW, "java/lang/StringBuilder");
            m.visitInsn(Opcodes.DUP);
            m.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/StringBuilder", "<init>", "()V", false);
            for (int i = 0; i < 60; i++) {
                m.visitLdcInsn("a");
                m.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/StringBuilder", "append",
                        "(Ljava/lang/String;)Ljava/lang/StringBuilder;", false);
            }
            m.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/StringBuilder", "toString", "()Ljava/lang/String;",
                    false);
            execute(m);
        }));
        assertEquals(1, parsed.flowMethodsSkipped());
    }

    @Test
    void aMethodAboveTheInstructionLimitIsSkippedAndCounted() {
        ParsedClass parsed = parse(generated(m -> {
            m.visitVarInsn(Opcodes.ALOAD, 0);
            m.visitVarInsn(Opcodes.ALOAD, 1);
            execute(m);
            for (int i = 0; i < 21_000; i++) {
                m.visitInsn(Opcodes.NOP);
            }
        }));
        assertTrue(parsed.sqlFlows().isEmpty());
        assertEquals(1, parsed.flowMethodsSkipped());
    }

    @Test
    void aMethodThatCannotBeAnalysedIsCountedAsSkipped() {
        ParsedClass parsed = parse(generated(m -> {
            m.visitVarInsn(Opcodes.ALOAD, 0);
            m.visitVarInsn(Opcodes.ALOAD, 1);
            execute(m);
            m.visitInsn(Opcodes.POP);
            m.visitInsn(Opcodes.POP);
        }));
        assertEquals(1, parsed.flowMethodsSkipped());
    }

    @Test
    void aCallWithoutAStringArgumentIsNotASink() {
        ParsedClass parsed = parse(generated(m -> {
            m.visitVarInsn(Opcodes.ALOAD, 0);
            m.visitMethodInsn(Opcodes.INVOKEINTERFACE, "java/sql/Statement", "execute", "()Z", true);
            m.visitInsn(Opcodes.POP);
        }));
        assertTrue(parsed.sqlFlows().isEmpty());
        assertEquals(0, parsed.flowMethodsSkipped());
    }

    @Test
    void anotherInvokedynamicIsNotAConcatenation() {
        ParsedClass parsed = parse(generated(m -> {
            m.visitVarInsn(Opcodes.ALOAD, 0);
            m.visitVarInsn(Opcodes.ALOAD, 1);
            m.visitInvokeDynamicInsn("run", "(Ljava/lang/String;)Ljava/lang/String;",
                    new Handle(Opcodes.H_INVOKESTATIC, "x/Boot", "boot", "()V", false));
            execute(m);
        }));
        assertTrue(parsed.sqlFlows().isEmpty());
    }
}
