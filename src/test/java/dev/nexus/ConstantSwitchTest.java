package dev.nexus;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.nexus.bytecode.ClassFileParser;
import dev.nexus.bytecode.ParseBudget;
import dev.nexus.bytecode.ParsedClass;
import dev.nexus.bytecode.SqlFlowPass;
import dev.nexus.domain.ClassOrigin;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * A {@code switch} whose key is a known constant keeps only the case that key selects. The method built here has three
 * destinations (case 65, case 67 and the default); exactly one of them passes the parameter to the database and the
 * other two pass constants, so the parameter flows exactly when the key selects the destination that carries it.
 */
class ConstantSwitchTest {

    private static final String STRING = "Ljava/lang/String;";

    private static final int FIRST = 0;
    private static final int SECOND = 1;
    private static final int DEFAULT = 2;

    /** Which instruction produces the key of the switch. */
    private enum Key {
        CHAR_AT_CONSTANT, CHAR_AT_PARAMETER_TEXT, INT_PARAMETER, CONSTANT_INT, SUM_OF_CONSTANTS, TWO_VALUES
    }

    private static void destination(MethodVisitor m, boolean carriesParameter, String constant, Label end) {
        if (carriesParameter) {
            m.visitVarInsn(Opcodes.ALOAD, 1);
        } else {
            m.visitLdcInsn(constant);
        }
        m.visitJumpInsn(Opcodes.GOTO, end);
    }

    private static boolean flows(boolean table, Key key, String text, int index, int carrier) {
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "x/Gen", null, "java/lang/Object", null);
        MethodVisitor m = writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "m",
                "(Ljava/sql/Statement;" + STRING + "I)V", null, null);
        m.visitCode();
        m.visitVarInsn(Opcodes.ALOAD, 0);
        switch (key) {
            case CHAR_AT_CONSTANT -> {
                m.visitLdcInsn(text);
                m.visitVarInsn(Opcodes.ASTORE, 3);
                m.visitVarInsn(Opcodes.ALOAD, 3);
                m.visitLdcInsn(index);
                m.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/String", "charAt", "(I)C", false);
                m.visitVarInsn(Opcodes.ISTORE, 4);
                m.visitVarInsn(Opcodes.ILOAD, 4);
            }
            case CHAR_AT_PARAMETER_TEXT -> {
                m.visitVarInsn(Opcodes.ALOAD, 1);
                m.visitLdcInsn(index);
                m.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/String", "charAt", "(I)C", false);
            }
            case INT_PARAMETER -> m.visitVarInsn(Opcodes.ILOAD, 2);
            case SUM_OF_CONSTANTS -> {
                m.visitLdcInsn(index - 1);
                m.visitInsn(Opcodes.ICONST_1);
                m.visitInsn(Opcodes.IADD);
            }
            case TWO_VALUES -> {
                // the key is 65 on one path and 67 on the other, decided by a parameter
                Label other = new Label();
                Label join = new Label();
                m.visitVarInsn(Opcodes.ILOAD, 2);
                m.visitJumpInsn(Opcodes.IFEQ, other);
                m.visitLdcInsn(65);
                m.visitVarInsn(Opcodes.ISTORE, 4);
                m.visitJumpInsn(Opcodes.GOTO, join);
                m.visitLabel(other);
                m.visitLdcInsn(67);
                m.visitVarInsn(Opcodes.ISTORE, 4);
                m.visitLabel(join);
                m.visitVarInsn(Opcodes.ILOAD, 4);
            }
            default -> m.visitLdcInsn(index);
        }
        Label first = new Label();
        Label second = new Label();
        Label other = new Label();
        Label end = new Label();
        if (table) {
            m.visitTableSwitchInsn(65, 67, other, first, other, second);
        } else {
            m.visitLookupSwitchInsn(other, new int[] {65, 67}, new Label[] {first, second});
        }
        m.visitLabel(first);
        destination(m, carrier == FIRST, "a", end);
        m.visitLabel(second);
        destination(m, carrier == SECOND, "b", end);
        m.visitLabel(other);
        m.visitLdcInsn(carrier == DEFAULT ? "unused" : "c");
        if (carrier == DEFAULT) {
            m.visitInsn(Opcodes.POP);
            m.visitVarInsn(Opcodes.ALOAD, 1);
        }
        m.visitLabel(end);
        m.visitMethodInsn(Opcodes.INVOKEINTERFACE, "java/sql/Statement", "execute", "(" + STRING + ")Z", true);
        m.visitInsn(Opcodes.POP);
        m.visitInsn(Opcodes.RETURN);
        m.visitMaxs(0, 0);
        m.visitEnd();
        writer.visitEnd();
        ParsedClass parsed = new ClassFileParser().parse(writer.toByteArray(), "x/Gen.class", ClassOrigin.APPLICATION,
                null, s -> false, new ParseBudget(100_000, 100_000));
        List<?> found = SqlFlowPass.complete(List.of(parsed)).get(0).sqlFlows();
        return !found.isEmpty();
    }

    /** "ABC" at index 0, 1 and 2 selects the first case, the default and the second case. */
    private static final int[] SELECTED = {FIRST, DEFAULT, SECOND};

    @Test
    void aSwitchOnACharacterOfAConstantTextTakesOnlyTheDestinationTheCharacterSelects() {
        for (boolean table : List.of(false, true)) {
            for (int index = 0; index < 3; index++) {
                for (int carrier : new int[] {FIRST, SECOND, DEFAULT}) {
                    assertEquals(carrier == SELECTED[index], flows(table, Key.CHAR_AT_CONSTANT, "ABC", index, carrier),
                            "table=" + table + " index=" + index + " carrier=" + carrier);
                }
            }
        }
    }

    @Test
    void aTextWithOtherCharactersSelectsTheDefault() {
        for (boolean table : List.of(false, true)) {
            assertEquals(true, flows(table, Key.CHAR_AT_CONSTANT, "XYZ", 0, DEFAULT));
            assertEquals(false, flows(table, Key.CHAR_AT_CONSTANT, "XYZ", 0, FIRST));
            assertEquals(false, flows(table, Key.CHAR_AT_CONSTANT, "XYZ", 0, SECOND));
        }
    }

    @Test
    void aConstantKeyAndASumOfConstantsSelectTheirCase() {
        for (boolean table : List.of(false, true)) {
            for (Key key : List.of(Key.CONSTANT_INT, Key.SUM_OF_CONSTANTS)) {
                assertEquals(true, flows(table, key, "", 65, FIRST), key.name());
                assertEquals(false, flows(table, key, "", 65, SECOND), key.name());
                assertEquals(false, flows(table, key, "", 65, DEFAULT), key.name());
                assertEquals(true, flows(table, key, "", 67, SECOND), key.name());
                assertEquals(false, flows(table, key, "", 67, FIRST), key.name());
                assertEquals(true, flows(table, key, "", 70, DEFAULT), key.name());
                assertEquals(false, flows(table, key, "", 70, FIRST), key.name());
                assertEquals(false, flows(table, key, "", 70, SECOND), key.name());
            }
        }
    }

    @Test
    void aKeyThatIsNotConstantKeepsEveryCase() {
        for (boolean table : List.of(false, true)) {
            for (Key key : List.of(Key.INT_PARAMETER, Key.CHAR_AT_PARAMETER_TEXT)) {
                for (int carrier : new int[] {FIRST, SECOND, DEFAULT}) {
                    assertEquals(true, flows(table, key, "", 2, carrier), key + " " + carrier);
                }
            }
        }
    }

    @Test
    void aKeyThatHasTwoValuesOnTwoPathsKeepsBothCasesAndNotTheDefault() {
        for (boolean table : List.of(false, true)) {
            assertEquals(true, flows(table, Key.TWO_VALUES, "", 0, FIRST));
            assertEquals(true, flows(table, Key.TWO_VALUES, "", 0, SECOND));
            assertEquals(true, flows(table, Key.TWO_VALUES, "", 0, DEFAULT));
        }
    }

    @Test
    void anIndexOutsideTheTextIsNotDecided() {
        for (boolean table : List.of(false, true)) {
            for (int carrier : new int[] {FIRST, SECOND, DEFAULT}) {
                assertEquals(true, flows(table, Key.CHAR_AT_CONSTANT, "ABC", 7, carrier));
                assertEquals(true, flows(table, Key.CHAR_AT_CONSTANT, "ABC", -1, carrier));
            }
        }
    }
}
