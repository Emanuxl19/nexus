package dev.nexus;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.nexus.bytecode.ClassFileParser;
import dev.nexus.bytecode.ParseBudget;
import dev.nexus.bytecode.ParsedClass;
import dev.nexus.bytecode.SqlFlowPass;
import dev.nexus.domain.ClassOrigin;
import java.util.List;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * A conditional jump on integer constants is decided at analysis time. Each method generated here has a jump whose
 * taken branch passes the parameter to the database and whose other branch passes a constant, so the parameter flows
 * exactly when the jump is always taken.
 */
class ConstantPrunerTest {

    private static boolean flows(int jump, Consumer<MethodVisitor> operands) {
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "x/Gen", null, "java/lang/Object", null);
        MethodVisitor m = writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "m",
                "(Ljava/sql/Statement;Ljava/lang/String;)V", null, null);
        m.visitCode();
        m.visitVarInsn(Opcodes.ALOAD, 0);
        operands.accept(m);
        Label taken = new Label();
        Label end = new Label();
        m.visitJumpInsn(jump, taken);
        m.visitLdcInsn("safe");
        m.visitJumpInsn(Opcodes.GOTO, end);
        m.visitLabel(taken);
        m.visitVarInsn(Opcodes.ALOAD, 1);
        m.visitLabel(end);
        m.visitMethodInsn(Opcodes.INVOKEINTERFACE, "java/sql/Statement", "execute", "(Ljava/lang/String;)Z", true);
        m.visitInsn(Opcodes.POP);
        m.visitInsn(Opcodes.RETURN);
        m.visitMaxs(0, 0);
        m.visitEnd();
        writer.visitEnd();
        ParsedClass parsed = new ClassFileParser().parse(writer.toByteArray(), "x/Gen.class", ClassOrigin.APPLICATION,
                null, s -> false, new ParseBudget(10_000, 10_000));
        return !SqlFlowPass.complete(List.of(parsed)).get(0).sqlFlows().isEmpty();
    }

    private static Consumer<MethodVisitor> ints(int... values) {
        return m -> {
            for (int value : values) {
                m.visitLdcInsn(value);
            }
        };
    }

    @Test
    void singleOperandJumpsAreDecidedByTheConstant() {
        int[][] cases = {{Opcodes.IFEQ, 0}, {Opcodes.IFEQ, 1}, {Opcodes.IFNE, 1}, {Opcodes.IFNE, 0},
            {Opcodes.IFLT, -1}, {Opcodes.IFLT, 0}, {Opcodes.IFGE, 0}, {Opcodes.IFGE, -1}, {Opcodes.IFGT, 1},
            {Opcodes.IFGT, 0}, {Opcodes.IFLE, 0}, {Opcodes.IFLE, 1}};
        boolean[] taken = {true, false, true, false, true, false, true, false, true, false, true, false};
        for (int i = 0; i < cases.length; i++) {
            assertEquals(taken[i], flows(cases[i][0], ints(cases[i][1])), "opcode " + cases[i][0] + " on "
                    + cases[i][1]);
        }
    }

    @Test
    void twoOperandJumpsAreDecidedByTheConstants() {
        int[][] cases = {{Opcodes.IF_ICMPEQ, 4, 4}, {Opcodes.IF_ICMPEQ, 4, 5}, {Opcodes.IF_ICMPNE, 4, 5},
            {Opcodes.IF_ICMPNE, 4, 4}, {Opcodes.IF_ICMPLT, 3, 4}, {Opcodes.IF_ICMPLT, 4, 4},
            {Opcodes.IF_ICMPGE, 4, 4}, {Opcodes.IF_ICMPGE, 3, 4}, {Opcodes.IF_ICMPGT, 5, 4},
            {Opcodes.IF_ICMPGT, 4, 4}, {Opcodes.IF_ICMPLE, 4, 4}, {Opcodes.IF_ICMPLE, 5, 4}};
        boolean[] taken = {true, false, true, false, true, false, true, false, true, false, true, false};
        for (int i = 0; i < cases.length; i++) {
            assertEquals(taken[i], flows(cases[i][0], ints(cases[i][1], cases[i][2])),
                    "opcode " + cases[i][0] + " on " + cases[i][1] + "," + cases[i][2]);
        }
    }

    @Test
    void arithmeticOnConstantsIsEvaluated() {
        Consumer<MethodVisitor> sub = m -> {
            m.visitLdcInsn(10);
            m.visitLdcInsn(3);
            m.visitInsn(Opcodes.ISUB);
            m.visitIntInsn(Opcodes.BIPUSH, 7);
        };
        assertEquals(true, flows(Opcodes.IF_ICMPEQ, sub));
        Consumer<MethodVisitor> divideAndRemainder = m -> {
            m.visitLdcInsn(17);
            m.visitInsn(Opcodes.ICONST_5);
            m.visitInsn(Opcodes.IDIV);
            m.visitLdcInsn(17);
            m.visitInsn(Opcodes.ICONST_5);
            m.visitInsn(Opcodes.IREM);
            m.visitInsn(Opcodes.IMUL);
            m.visitIntInsn(Opcodes.SIPUSH, 6);
        };
        assertEquals(true, flows(Opcodes.IF_ICMPEQ, divideAndRemainder));
        Consumer<MethodVisitor> negated = m -> {
            m.visitInsn(Opcodes.ICONST_2);
            m.visitInsn(Opcodes.INEG);
            m.visitInsn(Opcodes.ICONST_M1);
        };
        assertEquals(true, flows(Opcodes.IF_ICMPLT, negated));
        Consumer<MethodVisitor> sum = m -> {
            m.visitInsn(Opcodes.ICONST_1);
            m.visitInsn(Opcodes.ICONST_2);
            m.visitInsn(Opcodes.IADD);
            m.visitInsn(Opcodes.ICONST_3);
        };
        assertEquals(true, flows(Opcodes.IF_ICMPEQ, sum));
    }

    @Test
    void incrementOfAConstantKeepsItConstant() {
        Consumer<MethodVisitor> increment = m -> {
            m.visitInsn(Opcodes.ICONST_1);
            m.visitVarInsn(Opcodes.ISTORE, 2);
            m.visitIincInsn(2, 4);
            m.visitVarInsn(Opcodes.ILOAD, 2);
            m.visitInsn(Opcodes.ICONST_5);
        };
        assertEquals(true, flows(Opcodes.IF_ICMPEQ, increment));
    }

    @Test
    void theSmallestAndLargestInlineConstantsAreEvaluated() {
        Consumer<MethodVisitor> minusOne = m -> m.visitInsn(Opcodes.ICONST_M1);
        assertEquals(false, flows(Opcodes.IFGE, minusOne));
        assertEquals(true, flows(Opcodes.IFLT, minusOne));
        Consumer<MethodVisitor> five = m -> m.visitInsn(Opcodes.ICONST_5);
        assertEquals(false, flows(Opcodes.IFEQ, five));
        assertEquals(true, flows(Opcodes.IFNE, five));
    }

    @Test
    void aRemainderThatIsNotTheComparedValueNeverTakesTheJump() {
        Consumer<MethodVisitor> remainder = m -> {
            m.visitLdcInsn(17);
            m.visitInsn(Opcodes.ICONST_5);
            m.visitInsn(Opcodes.IREM);
            m.visitInsn(Opcodes.ICONST_3);
        };
        assertEquals(false, flows(Opcodes.IF_ICMPEQ, remainder));
    }

    @Test
    void divisionByZeroOrUnknownValuesKeepBothBranches() {
        Consumer<MethodVisitor> byZero = m -> {
            m.visitInsn(Opcodes.ICONST_5);
            m.visitInsn(Opcodes.ICONST_0);
            m.visitInsn(Opcodes.IDIV);
            m.visitInsn(Opcodes.ICONST_1);
        };
        assertEquals(true, flows(Opcodes.IF_ICMPGT, byZero));
        Consumer<MethodVisitor> remainderByZero = m -> {
            m.visitInsn(Opcodes.ICONST_5);
            m.visitInsn(Opcodes.ICONST_0);
            m.visitInsn(Opcodes.IREM);
            m.visitInsn(Opcodes.ICONST_1);
        };
        assertEquals(true, flows(Opcodes.IF_ICMPGT, remainderByZero));
        Consumer<MethodVisitor> unknown = m -> {
            m.visitVarInsn(Opcodes.ALOAD, 1);
            m.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/String", "length", "()I", false);
            m.visitInsn(Opcodes.ICONST_1);
        };
        assertEquals(true, flows(Opcodes.IF_ICMPGT, unknown));
        Consumer<MethodVisitor> unknownThenConstant = m -> {
            m.visitVarInsn(Opcodes.ALOAD, 1);
            m.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/String", "length", "()I", false);
        };
        assertEquals(true, flows(Opcodes.IFEQ, unknownThenConstant));
    }

    @Test
    void aJumpOnAReferenceIsNotDecided() {
        Consumer<MethodVisitor> reference = m -> m.visitVarInsn(Opcodes.ALOAD, 1);
        assertEquals(true, flows(Opcodes.IFNULL, reference));
        assertEquals(true, flows(Opcodes.IFNONNULL, reference));
    }
}
