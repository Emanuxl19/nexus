package dev.nexus.bytecode;

import java.util.ArrayList;
import java.util.List;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.IincInsnNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.IntInsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.AnalyzerException;
import org.objectweb.asm.tree.analysis.BasicInterpreter;
import org.objectweb.asm.tree.analysis.BasicValue;
import org.objectweb.asm.tree.analysis.Frame;
import org.objectweb.asm.tree.analysis.Interpreter;
import org.objectweb.asm.tree.analysis.Value;

/**
 * Removes the branch that can never run when a comparison involves only integer constants known from the method
 * itself, for example {@code (7 * 18) + n > 200} with {@code n = 106}. The jump is replaced by pops and, when the
 * branch is always taken, a goto; the unreachable code then has no frame and is ignored by the data-flow scan.
 * Only integers are evaluated; loops, merged values and anything else keep both branches.
 */
final class ConstantPruner {

    private ConstantPruner() {
    }

    /** A basic type plus, for an int, the one value it has on every path. Equality covers both parts. */
    private record Known(BasicValue basic, Integer constant) implements Value {

        @Override
        public int getSize() {
            return basic.getSize();
        }
    }

    private enum Decision {
        ALWAYS_TAKEN, NEVER_TAKEN, UNDECIDED
    }

    /** Delegates typing to the ASM basic interpreter and adds integer constants on top of it. */
    private static final class ConstInterpreter extends Interpreter<Known> {

        private final BasicInterpreter basic = new BasicInterpreter();

        ConstInterpreter() {
            super(Opcodes.ASM9);
        }

        private static Known wrap(BasicValue value) {
            return value == null ? null : new Known(value, null);
        }

        @Override
        public Known newValue(Type type) {
            return wrap(basic.newValue(type));
        }

        @Override
        public Known newOperation(AbstractInsnNode insn) throws AnalyzerException {
            return new Known(basic.newOperation(insn), constantOf(insn));
        }

        private static Integer constantOf(AbstractInsnNode insn) {
            int opcode = insn.getOpcode();
            if (opcode >= Opcodes.ICONST_M1 && opcode <= Opcodes.ICONST_5) {
                return opcode - Opcodes.ICONST_0;
            }
            if (opcode == Opcodes.BIPUSH || opcode == Opcodes.SIPUSH) {
                return ((IntInsnNode) insn).operand;
            }
            if (insn instanceof LdcInsnNode ldc && ldc.cst instanceof Integer number) {
                return number;
            }
            return null;
        }

        @Override
        public Known copyOperation(AbstractInsnNode insn, Known value) {
            return value;
        }

        @Override
        public Known unaryOperation(AbstractInsnNode insn, Known value) throws AnalyzerException {
            BasicValue result = basic.unaryOperation(insn, value.basic());
            if (result == null) {
                return null;
            }
            Integer constant = null;
            if (value.constant() != null) {
                if (insn.getOpcode() == Opcodes.INEG) {
                    constant = -value.constant();
                } else if (insn instanceof IincInsnNode increment) {
                    constant = value.constant() + increment.incr;
                }
            }
            return new Known(result, constant);
        }

        @Override
        public Known binaryOperation(AbstractInsnNode insn, Known left, Known right) throws AnalyzerException {
            BasicValue result = basic.binaryOperation(insn, left.basic(), right.basic());
            if (result == null) {
                return null;
            }
            return new Known(result, fold(insn.getOpcode(), left.constant(), right.constant()));
        }

        private static Integer fold(int opcode, Integer a, Integer b) {
            if (a == null || b == null) {
                return null;
            }
            return switch (opcode) {
                case Opcodes.IADD -> a + b;
                case Opcodes.ISUB -> a - b;
                case Opcodes.IMUL -> a * b;
                case Opcodes.IDIV -> b == 0 ? null : a / b;
                case Opcodes.IREM -> b == 0 ? null : a % b;
                default -> null;
            };
        }

        @Override
        public Known ternaryOperation(AbstractInsnNode insn, Known first, Known second, Known third)
                throws AnalyzerException {
            return wrap(basic.ternaryOperation(insn, first.basic(), second.basic(), third.basic()));
        }

        @Override
        public Known naryOperation(AbstractInsnNode insn, List<? extends Known> values) throws AnalyzerException {
            List<BasicValue> basics = new ArrayList<>(values.size());
            for (Known value : values) {
                basics.add(value.basic());
            }
            return wrap(basic.naryOperation(insn, basics));
        }

        @Override
        public void returnOperation(AbstractInsnNode insn, Known value, Known expected) throws AnalyzerException {
            basic.returnOperation(insn, value.basic(), expected.basic());
        }

        @Override
        public Known merge(Known first, Known second) {
            if (first.equals(second)) {
                return first;
            }
            return new Known(basic.merge(first.basic(), second.basic()), null);
        }
    }

    /** Rewrites {@code method} in place; leaves it untouched when the constants cannot be evaluated. */
    static void prune(String owner, MethodNode method) {
        try {
            Frame<Known>[] frames = new Analyzer<>(new ConstInterpreter()).analyze(owner, method);
            AbstractInsnNode[] insns = method.instructions.toArray();
            List<JumpInsnNode> decided = new ArrayList<>();
            List<Decision> decisions = new ArrayList<>();
            for (int i = 0; i < insns.length; i++) {
                if (insns[i] instanceof JumpInsnNode jump && frames[i] != null) {
                    Decision decision = decide(jump.getOpcode(), frames[i]);
                    if (decision != Decision.UNDECIDED) {
                        decided.add(jump);
                        decisions.add(decision);
                    }
                }
            }
            InsnList list = method.instructions;
            for (int i = 0; i < decided.size(); i++) {
                JumpInsnNode jump = decided.get(i);
                InsnList replacement = new InsnList();
                int operands = jump.getOpcode() >= Opcodes.IF_ICMPEQ ? 2 : 1;
                for (int k = 0; k < operands; k++) {
                    replacement.add(new InsnNode(Opcodes.POP));
                }
                if (decisions.get(i) == Decision.ALWAYS_TAKEN) {
                    replacement.add(new JumpInsnNode(Opcodes.GOTO, jump.label));
                }
                list.insert(jump, replacement);
                list.remove(jump);
            }
        } catch (AnalyzerException | RuntimeException e) {
            // keep both branches
        }
    }

    private static Decision decide(int opcode, Frame<Known> frame) {
        int top = frame.getStackSize();
        if (opcode >= Opcodes.IFEQ && opcode <= Opcodes.IFLE) {
            Integer a = frame.getStack(top - 1).constant();
            return a == null ? Decision.UNDECIDED : decision(switch (opcode) {
                case Opcodes.IFEQ -> a == 0;
                case Opcodes.IFNE -> a != 0;
                case Opcodes.IFLT -> a < 0;
                case Opcodes.IFGE -> a >= 0;
                case Opcodes.IFGT -> a > 0;
                default -> a <= 0;
            });
        }
        if (opcode >= Opcodes.IF_ICMPEQ && opcode <= Opcodes.IF_ICMPLE) {
            Integer a = frame.getStack(top - 2).constant();
            Integer b = frame.getStack(top - 1).constant();
            return a == null || b == null ? Decision.UNDECIDED : decision(switch (opcode) {
                case Opcodes.IF_ICMPEQ -> a.equals(b);
                case Opcodes.IF_ICMPNE -> !a.equals(b);
                case Opcodes.IF_ICMPLT -> a < b;
                case Opcodes.IF_ICMPGE -> a >= b;
                case Opcodes.IF_ICMPGT -> a > b;
                default -> a <= b;
            });
        }
        return Decision.UNDECIDED;
    }

    private static Decision decision(boolean taken) {
        return taken ? Decision.ALWAYS_TAKEN : Decision.NEVER_TAKEN;
    }
}
