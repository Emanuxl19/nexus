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
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.LookupSwitchInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TableSwitchInsnNode;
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
 * A {@code switch} whose key is a known constant keeps only the case that key selects. Integers, text literals and
 * {@code String.charAt} on a literal with a known index are evaluated; loops, merged values and anything else keep
 * both branches.
 */
final class ConstantPruner {

    private ConstantPruner() {
    }

    /**
     * A basic type plus, for an int or a text, the one value it has on every path. Equality covers both parts.
     */
    private record Known(BasicValue basic, Object constant) implements Value {

        Integer intConstant() {
            return constant instanceof Integer number ? number : null;
        }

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

        private static Object constantOf(AbstractInsnNode insn) {
            int opcode = insn.getOpcode();
            if (opcode >= Opcodes.ICONST_M1 && opcode <= Opcodes.ICONST_5) {
                return opcode - Opcodes.ICONST_0;
            }
            if (opcode == Opcodes.BIPUSH || opcode == Opcodes.SIPUSH) {
                return ((IntInsnNode) insn).operand;
            }
            if (insn instanceof LdcInsnNode ldc && (ldc.cst instanceof Integer || ldc.cst instanceof String)) {
                return ldc.cst;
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
            if (value.intConstant() != null) {
                if (insn.getOpcode() == Opcodes.INEG) {
                    constant = -value.intConstant();
                } else if (insn instanceof IincInsnNode increment) {
                    constant = value.intConstant() + increment.incr;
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
            return new Known(result, fold(insn.getOpcode(), left.intConstant(), right.intConstant()));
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
            BasicValue result = basic.naryOperation(insn, basics);
            if (result == null) {
                return null;
            }
            return new Known(result, charAt(insn, values));
        }

        /** The code of {@code "literal".charAt(i)} when the text and the index are known and in range. */
        private static Integer charAt(AbstractInsnNode insn, List<? extends Known> values) {
            if (insn instanceof MethodInsnNode call && call.getOpcode() == Opcodes.INVOKEVIRTUAL
                    && call.owner.equals("java/lang/String") && call.name.equals("charAt") && values.size() == 2
                    && values.get(0).constant() instanceof String text && values.get(1).intConstant() != null) {
                int index = values.get(1).intConstant();
                return index >= 0 && index < text.length() ? Integer.valueOf(text.charAt(index)) : null;
            }
            return null;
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
            List<AbstractInsnNode> switches = new ArrayList<>();
            List<LabelNode> chosen = new ArrayList<>();
            for (int i = 0; i < insns.length; i++) {
                if (frames[i] != null && (insns[i] instanceof TableSwitchInsnNode
                        || insns[i] instanceof LookupSwitchInsnNode)) {
                    Integer key = frames[i].getStack(frames[i].getStackSize() - 1).intConstant();
                    LabelNode target = key == null ? null : target(insns[i], key);
                    if (target != null) {
                        switches.add(insns[i]);
                        chosen.add(target);
                    }
                }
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
            for (int i = 0; i < switches.size(); i++) {
                InsnList replacement = new InsnList();
                replacement.add(new InsnNode(Opcodes.POP));
                replacement.add(new JumpInsnNode(Opcodes.GOTO, chosen.get(i)));
                list.insert(switches.get(i), replacement);
                list.remove(switches.get(i));
            }
        } catch (AnalyzerException | RuntimeException e) {
            // keep both branches
        }
    }

    /** The label a switch jumps to for a known key. */
    private static LabelNode target(AbstractInsnNode insn, int key) {
        if (insn instanceof TableSwitchInsnNode table) {
            return key >= table.min && key <= table.max ? table.labels.get(key - table.min) : table.dflt;
        }
        LookupSwitchInsnNode lookup = (LookupSwitchInsnNode) insn;
        int at = lookup.keys.indexOf(key);
        return at >= 0 ? lookup.labels.get(at) : lookup.dflt;
    }

    private static Decision decide(int opcode, Frame<Known> frame) {
        int top = frame.getStackSize();
        if (opcode >= Opcodes.IFEQ && opcode <= Opcodes.IFLE) {
            Integer a = frame.getStack(top - 1).intConstant();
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
            Integer a = frame.getStack(top - 2).intConstant();
            Integer b = frame.getStack(top - 1).intConstant();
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
