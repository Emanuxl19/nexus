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
 * A list or map built in a straight line has a known state, so reading one element takes the origin of that element.
 * The method built here is {@code m(Statement st, String p, boolean c, int i)}: the container lives in local 4, the
 * parameter {@code p} is the tainted value and every other value is a constant. Execution of the element read is the sink.
 */
class KnownContainerTest {

    private static final String STRING = "Ljava/lang/String;";
    private static final String OBJECT = "Ljava/lang/Object;";

    private static boolean flows(Consumer<MethodVisitor> body) {
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "x/Gen", null, "java/lang/Object", null);
        MethodVisitor m = writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "m",
                "(Ljava/sql/Statement;" + STRING + "ZI)V", null, null);
        m.visitCode();
        body.accept(m);
        m.visitInsn(Opcodes.RETURN);
        m.visitMaxs(0, 0);
        m.visitEnd();
        MethodVisitor sink = writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "keep",
                "(Ljava/util/List;)V", null, null);
        sink.visitCode();
        sink.visitInsn(Opcodes.RETURN);
        sink.visitMaxs(0, 0);
        sink.visitEnd();
        writer.visitEnd();
        ParsedClass parsed = new ClassFileParser().parse(writer.toByteArray(), "x/Gen.class", ClassOrigin.APPLICATION,
                null, s -> false, new ParseBudget(100_000, 100_000));
        return !SqlFlowPass.complete(List.of(parsed)).get(0).sqlFlows().isEmpty();
    }

    private static void create(MethodVisitor m, String type) {
        m.visitTypeInsn(Opcodes.NEW, type);
        m.visitInsn(Opcodes.DUP);
        m.visitMethodInsn(Opcodes.INVOKESPECIAL, type, "<init>", "()V", false);
        m.visitVarInsn(Opcodes.ASTORE, 4);
    }

    /** {@code value} is a constant text, or {@code null} for the tainted parameter. */
    private static void push(MethodVisitor m, String value) {
        if (value == null) {
            m.visitVarInsn(Opcodes.ALOAD, 1);
        } else {
            m.visitLdcInsn(value);
        }
    }

    private static void add(MethodVisitor m, String value) {
        m.visitVarInsn(Opcodes.ALOAD, 4);
        push(m, value);
        m.visitMethodInsn(Opcodes.INVOKEINTERFACE, "java/util/List", "add", "(" + OBJECT + ")Z", true);
        m.visitInsn(Opcodes.POP);
    }

    private static void remove(MethodVisitor m, int index) {
        m.visitVarInsn(Opcodes.ALOAD, 4);
        pushInt(m, index);
        m.visitMethodInsn(Opcodes.INVOKEINTERFACE, "java/util/List", "remove", "(I)" + OBJECT, true);
        m.visitInsn(Opcodes.POP);
    }

    private static void put(MethodVisitor m, String key, String value) {
        m.visitVarInsn(Opcodes.ALOAD, 4);
        m.visitLdcInsn(key);
        push(m, value);
        m.visitMethodInsn(Opcodes.INVOKEINTERFACE, "java/util/Map", "put", "(" + OBJECT + OBJECT + ")" + OBJECT, true);
        m.visitInsn(Opcodes.POP);
    }

    /** {@code execute((String) list.get(index))}. */
    private static void readList(MethodVisitor m, Consumer<MethodVisitor> index) {
        m.visitVarInsn(Opcodes.ALOAD, 0);
        m.visitVarInsn(Opcodes.ALOAD, 4);
        index.accept(m);
        m.visitMethodInsn(Opcodes.INVOKEINTERFACE, "java/util/List", "get", "(I)" + OBJECT, true);
        execute(m);
    }

    private static void readList(MethodVisitor m, int index) {
        readList(m, mv -> pushInt(mv, index));
    }

    /** The shortest instruction for the integer, as a compiler chooses. */
    private static void pushInt(MethodVisitor m, int value) {
        if (value >= -1 && value <= 5) {
            m.visitInsn(Opcodes.ICONST_0 + value);
        } else if (value >= Byte.MIN_VALUE && value <= Byte.MAX_VALUE) {
            m.visitIntInsn(Opcodes.BIPUSH, value);
        } else if (value >= Short.MIN_VALUE && value <= Short.MAX_VALUE) {
            m.visitIntInsn(Opcodes.SIPUSH, value);
        } else {
            m.visitLdcInsn(value);
        }
    }

    private static void readMap(MethodVisitor m, String key) {
        m.visitVarInsn(Opcodes.ALOAD, 0);
        m.visitVarInsn(Opcodes.ALOAD, 4);
        m.visitLdcInsn(key);
        m.visitMethodInsn(Opcodes.INVOKEINTERFACE, "java/util/Map", "get", "(" + OBJECT + ")" + OBJECT, true);
        execute(m);
    }

    private static void execute(MethodVisitor m) {
        m.visitTypeInsn(Opcodes.CHECKCAST, "java/lang/String");
        m.visitMethodInsn(Opcodes.INVOKEINTERFACE, "java/sql/Statement", "execute", "(" + STRING + ")Z", true);
        m.visitInsn(Opcodes.POP);
    }

    /** The idiom of the Benchmark: three adds, one remove of the first, then a read. */
    private static boolean idiom(int readIndex) {
        return flows(m -> {
            create(m, "java/util/ArrayList");
            add(m, "safe");
            add(m, null);
            add(m, "moresafe");
            remove(m, 0);
            readList(m, readIndex);
        });
    }

    @Test
    void theListIdiomTakesTheElementThatIsReallyThere() {
        assertEquals(true, idiom(0));
        assertEquals(false, idiom(1));
    }

    @Test
    void anIndexThatIsNotInTheListFallsBackToTheContainer() {
        assertEquals(false, idiom(2));
        assertEquals(false, idiom(-1));
    }

    @Test
    void otherListClassesAndInvocationKindsWork() {
        assertEquals(true, flows(m -> {
            create(m, "java/util/LinkedList");
            add(m, null);
            readList(m, 0);
        }));
        assertEquals(false, flows(m -> {
            create(m, "java/util/LinkedList");
            add(m, "safe");
            add(m, null);
            readList(m, 0);
        }));
    }

    @Test
    void aMapGivesTheValueOfTheKeyAndTheLastPutWins() {
        for (String key : List.of("keyA", "keyB", "keyC")) {
            boolean expected = key.equals("keyB");
            assertEquals(expected, flows(m -> {
                create(m, "java/util/HashMap");
                put(m, "keyA", "a");
                put(m, "keyB", null);
                put(m, "keyC", "c");
                readMap(m, key);
            }), key);
        }
        assertEquals(false, flows(m -> {
            create(m, "java/util/HashMap");
            put(m, "k", null);
            put(m, "k", "safe");
            readMap(m, "k");
        }));
        assertEquals(true, flows(m -> {
            create(m, "java/util/LinkedHashMap");
            put(m, "k", "safe");
            put(m, "k", null);
            readMap(m, "k");
        }));
        assertEquals(false, flows(m -> {
            create(m, "java/util/HashMap");
            put(m, "k", null);
            readMap(m, "missing");
        }));
    }

    @Test
    void aBranchBetweenTheCreationAndTheReadFallsBack() {
        assertEquals(false, flows(m -> {
            create(m, "java/util/ArrayList");
            add(m, null);
            Label skip = new Label();
            m.visitVarInsn(Opcodes.ILOAD, 2);
            m.visitJumpInsn(Opcodes.IFEQ, skip);
            add(m, "safe");
            m.visitLabel(skip);
            readList(m, 0);
        }));
        // the branch comes before the creation: the trecho between creation and read is straight
        assertEquals(true, flows(m -> {
            Label skip = new Label();
            m.visitVarInsn(Opcodes.ILOAD, 2);
            m.visitJumpInsn(Opcodes.IFEQ, skip);
            m.visitInsn(Opcodes.NOP);
            m.visitLabel(skip);
            create(m, "java/util/ArrayList");
            add(m, null);
            readList(m, 0);
        }));
    }

    @Test
    void aLabelThatSomethingJumpsToInsideTheRangeFallsBack() {
        // a jump from after the read goes back to a label between the creation and the read
        assertEquals(false, flows(m -> {
            create(m, "java/util/ArrayList");
            Label again = new Label();
            m.visitLabel(again);
            add(m, null);
            readList(m, 0);
            m.visitVarInsn(Opcodes.ILOAD, 2);
            m.visitJumpInsn(Opcodes.IFNE, again);
        }));
    }

    @Test
    void aContainerThatEscapesFallsBack() {
        assertEquals(false, flows(m -> {
            create(m, "java/util/ArrayList");
            add(m, null);
            m.visitVarInsn(Opcodes.ALOAD, 4);
            m.visitMethodInsn(Opcodes.INVOKESTATIC, "x/Gen", "keep", "(Ljava/util/List;)V", false);
            readList(m, 0);
        }));
    }

    @Test
    void anOperationTheModelDoesNotKnowFallsBack() {
        // add(int, Object)
        assertEquals(false, flows(m -> {
            create(m, "java/util/ArrayList");
            m.visitVarInsn(Opcodes.ALOAD, 4);
            m.visitInsn(Opcodes.ICONST_0);
            m.visitVarInsn(Opcodes.ALOAD, 1);
            m.visitMethodInsn(Opcodes.INVOKEINTERFACE, "java/util/List", "add", "(I" + OBJECT + ")V", true);
            readList(m, 0);
        }));
        // remove with an index that is not a constant
        assertEquals(false, flows(m -> {
            create(m, "java/util/ArrayList");
            add(m, null);
            m.visitVarInsn(Opcodes.ALOAD, 4);
            m.visitVarInsn(Opcodes.ILOAD, 3);
            m.visitMethodInsn(Opcodes.INVOKEINTERFACE, "java/util/List", "remove", "(I)" + OBJECT, true);
            m.visitInsn(Opcodes.POP);
            readList(m, 0);
        }));
        // a read whose index is not a constant
        assertEquals(false, flows(m -> {
            create(m, "java/util/ArrayList");
            add(m, null);
            readList(m, mv -> mv.visitVarInsn(Opcodes.ILOAD, 3));
        }));
        // a put whose key is not a constant
        assertEquals(false, flows(m -> {
            create(m, "java/util/HashMap");
            m.visitVarInsn(Opcodes.ALOAD, 4);
            m.visitVarInsn(Opcodes.ALOAD, 1);
            m.visitVarInsn(Opcodes.ALOAD, 1);
            m.visitMethodInsn(Opcodes.INVOKEINTERFACE, "java/util/Map", "put", "(" + OBJECT + OBJECT + ")" + OBJECT, true);
            m.visitInsn(Opcodes.POP);
            readMap(m, "k");
        }));
    }

    @Test
    void aListBuiltFromAnotherCollectionFallsBack() {
        // new ArrayList(Collection): the starting contents are not known
        assertEquals(false, flows(m -> {
            m.visitTypeInsn(Opcodes.NEW, "java/util/ArrayList");
            m.visitInsn(Opcodes.DUP);
            m.visitInsn(Opcodes.ACONST_NULL);
            m.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/util/ArrayList", "<init>", "(Ljava/util/Collection;)V", false);
            m.visitVarInsn(Opcodes.ASTORE, 4);
            add(m, null);
            readList(m, 0);
        }));
    }

    @Test
    void aReadThatDoesNotChangeTheStateIsAllowedBetween() {
        assertEquals(true, flows(m -> {
            create(m, "java/util/ArrayList");
            add(m, null);
            m.visitVarInsn(Opcodes.ALOAD, 4);
            m.visitMethodInsn(Opcodes.INVOKEINTERFACE, "java/util/List", "size", "()I", true);
            m.visitInsn(Opcodes.POP);
            readList(m, 0);
        }));
    }

    private static void stash(MethodVisitor m, int opcode) {
        if (opcode == Opcodes.PUTSTATIC) {
            m.visitVarInsn(Opcodes.ALOAD, 4);
            m.visitFieldInsn(Opcodes.PUTSTATIC, "x/Gen", "f", "Ljava/util/List;");
        } else if (opcode == Opcodes.PUTFIELD) {
            m.visitInsn(Opcodes.ACONST_NULL);
            m.visitVarInsn(Opcodes.ALOAD, 4);
            m.visitFieldInsn(Opcodes.PUTFIELD, "x/Gen", "g", "Ljava/util/List;");
        } else {
            m.visitInsn(Opcodes.ICONST_1);
            m.visitTypeInsn(Opcodes.ANEWARRAY, "java/lang/Object");
            m.visitInsn(Opcodes.DUP);
            m.visitInsn(Opcodes.ICONST_0);
            m.visitVarInsn(Opcodes.ALOAD, 4);
            m.visitInsn(Opcodes.AASTORE);
            m.visitInsn(Opcodes.POP);
        }
    }

    @Test
    void aContainerStoredAnywhereElseEscapes() {
        for (int opcode : new int[] {Opcodes.PUTSTATIC, Opcodes.PUTFIELD, Opcodes.AASTORE}) {
            assertEquals(false, flows(m -> {
                create(m, "java/util/ArrayList");
                add(m, null);
                stash(m, opcode);
                readList(m, 0);
            }), "opcode " + opcode);
        }
    }

    @Test
    void callsThatDoNotTouchTheContainerAreIgnored() {
        assertEquals(true, flows(m -> {
            create(m, "java/util/ArrayList");
            add(m, null);
            m.visitInsn(Opcodes.ICONST_0);
            m.visitMethodInsn(Opcodes.INVOKESTATIC, "java/lang/Math", "abs", "(I)I", false);
            m.visitInsn(Opcodes.POP);
            m.visitVarInsn(Opcodes.ALOAD, 0);
            m.visitMethodInsn(Opcodes.INVOKEINTERFACE, "java/sql/Statement", "getFetchSize", "()I", true);
            m.visitInsn(Opcodes.POP);
            readList(m, 0);
        }));
    }

    @Test
    void operationsOutsideTheModelFallBack() {
        assertEquals(false, flows(m -> {
            create(m, "java/util/ArrayList");
            add(m, null);
            remove(m, 5);
            readList(m, 0);
        }));
        assertEquals(false, flows(m -> {
            create(m, "java/util/ArrayList");
            add(m, null);
            m.visitVarInsn(Opcodes.ALOAD, 4);
            m.visitInsn(Opcodes.ICONST_0);
            m.visitLdcInsn("safe");
            m.visitMethodInsn(Opcodes.INVOKEINTERFACE, "java/util/List", "set", "(I" + OBJECT + ")" + OBJECT, true);
            m.visitInsn(Opcodes.POP);
            readList(m, 0);
        }));
        assertEquals(false, flows(m -> {
            create(m, "java/util/HashMap");
            put(m, "k", null);
            m.visitVarInsn(Opcodes.ALOAD, 4);
            m.visitLdcInsn("k");
            m.visitLdcInsn("safe");
            m.visitMethodInsn(Opcodes.INVOKEINTERFACE, "java/util/Map", "putIfAbsent", "(" + OBJECT + OBJECT + ")" + OBJECT, true);
            m.visitInsn(Opcodes.POP);
            readMap(m, "k");
        }));
    }

    @Test
    void switchesAndHandlersElsewhereInTheMethodDoNotBlockAStraightStretch() {
        assertEquals(true, flows(m -> {
            Label start = new Label();
            Label end = new Label();
            Label handler = new Label();
            Label after = new Label();
            m.visitTryCatchBlock(start, end, handler, null);
            m.visitLabel(start);
            m.visitInsn(Opcodes.NOP);
            m.visitLabel(end);
            Label one = new Label();
            m.visitVarInsn(Opcodes.ILOAD, 3);
            m.visitTableSwitchInsn(0, 0, one, one);
            m.visitLabel(one);
            Label two = new Label();
            m.visitVarInsn(Opcodes.ILOAD, 3);
            m.visitLookupSwitchInsn(two, new int[] {0}, new Label[] {two});
            m.visitLabel(two);
            create(m, "java/util/ArrayList");
            add(m, null);
            readList(m, 0);
            m.visitJumpInsn(Opcodes.GOTO, after);
            m.visitLabel(handler);
            m.visitInsn(Opcodes.POP);
            m.visitLabel(after);
        }));
    }

    @Test
    void aSwitchInsideTheStretchFallsBack() {
        for (boolean table : new boolean[] {true, false}) {
            assertEquals(false, flows(m -> {
                create(m, "java/util/ArrayList");
                add(m, null);
                Label next = new Label();
                m.visitVarInsn(Opcodes.ILOAD, 3);
                if (table) {
                    m.visitTableSwitchInsn(0, 0, next, next);
                } else {
                    m.visitLookupSwitchInsn(next, new int[] {0}, new Label[] {next});
                }
                m.visitLabel(next);
                readList(m, 0);
            }), "table=" + table);
        }
    }

    @Test
    void everyFormOfIntegerConstantIsRead() {
        // eight elements, the parameter at index 6 (a byte constant) and index 40000 (a constant pool integer, out of range)
        assertEquals(true, flows(m -> {
            create(m, "java/util/ArrayList");
            for (int k = 0; k < 8; k++) {
                add(m, k == 6 ? null : "s");
            }
            readList(m, 6);
        }));
        assertEquals(false, flows(m -> {
            create(m, "java/util/ArrayList");
            add(m, null);
            readList(m, 40000);
        }));
        assertEquals(false, flows(m -> {
            create(m, "java/util/ArrayList");
            add(m, null);
            remove(m, 300);
            readList(m, 0);
        }));
    }

    @Test
    void aKeyOrIndexWithTwoValuesIsNotConstant() {
        assertEquals(false, flows(m -> {
            create(m, "java/util/ArrayList");
            add(m, null);
            readList(m, mv -> {
                Label other = new Label();
                Label join = new Label();
                mv.visitVarInsn(Opcodes.ILOAD, 2);
                mv.visitJumpInsn(Opcodes.IFEQ, other);
                mv.visitInsn(Opcodes.ICONST_0);
                mv.visitJumpInsn(Opcodes.GOTO, join);
                mv.visitLabel(other);
                mv.visitInsn(Opcodes.ICONST_1);
                mv.visitLabel(join);
            });
        }));
        assertEquals(false, flows(m -> {
            create(m, "java/util/HashMap");
            put(m, "a", null);
            m.visitVarInsn(Opcodes.ALOAD, 0);
            m.visitVarInsn(Opcodes.ALOAD, 4);
            Label other = new Label();
            Label join = new Label();
            m.visitVarInsn(Opcodes.ILOAD, 2);
            m.visitJumpInsn(Opcodes.IFEQ, other);
            m.visitLdcInsn("a");
            m.visitJumpInsn(Opcodes.GOTO, join);
            m.visitLabel(other);
            m.visitLdcInsn("b");
            m.visitLabel(join);
            m.visitMethodInsn(Opcodes.INVOKEINTERFACE, "java/util/Map", "get", "(" + OBJECT + ")" + OBJECT, true);
            execute(m);
        }));
    }

    @Test
    void aCollectionOfAnotherKindFallsBack() {
        assertEquals(false, flows(m -> {
            create(m, "java/util/Vector");
            add(m, null);
            readList(m, 0);
        }));
    }

    @Test
    void storingSomethingElseInAFieldDoesNotLetTheContainerEscape() {
        assertEquals(true, flows(m -> {
            create(m, "java/util/ArrayList");
            add(m, null);
            m.visitLdcInsn("unrelated");
            m.visitFieldInsn(Opcodes.PUTSTATIC, "x/Gen", "h", STRING);
            readList(m, 0);
        }));
    }

    @Test
    void removingAnElementByValueFallsBack() {
        assertEquals(false, flows(m -> {
            create(m, "java/util/ArrayList");
            add(m, null);
            m.visitVarInsn(Opcodes.ALOAD, 4);
            m.visitLdcInsn("safe");
            m.visitMethodInsn(Opcodes.INVOKEINTERFACE, "java/util/List", "remove", "(" + OBJECT + ")Z", true);
            m.visitInsn(Opcodes.POP);
            readList(m, 0);
        }));
    }

    @Test
    void twoReadsOfTheSameMethodAreEachDecidedOnTheirOwn() {
        assertEquals(true, flows(m -> {
            create(m, "java/util/ArrayList");
            add(m, "safe");
            add(m, null);
            readList(m, 0);
            readList(m, 1);
        }));
        assertEquals(false, flows(m -> {
            create(m, "java/util/ArrayList");
            add(m, "safe");
            add(m, "also safe");
            readList(m, 0);
            readList(m, 1);
        }));
    }

    /** A second local that refers to the same list: {@code l2 = l1}, kept in local 5. */
    private static void alias(MethodVisitor m) {
        m.visitVarInsn(Opcodes.ALOAD, 4);
        m.visitVarInsn(Opcodes.ASTORE, 5);
    }

    @Test
    void anOperationThroughAnAliasIsSeenAndTheReadIsExactBothWays() {
        // l2.add(param); l1.get(0) is the parameter
        assertEquals(true, flows(m -> {
            create(m, "java/util/ArrayList");
            alias(m);
            m.visitVarInsn(Opcodes.ALOAD, 5);
            push(m, null);
            m.visitMethodInsn(Opcodes.INVOKEINTERFACE, "java/util/List", "add", "(" + OBJECT + ")Z", true);
            m.visitInsn(Opcodes.POP);
            readList(m, 0);
        }));
        // l1.add("safe"); l2.add(param); l1.get(0) is the constant, l1.get(1) the parameter
        for (int index = 0; index < 2; index++) {
            int read = index;
            assertEquals(index == 1, flows(m -> {
                create(m, "java/util/ArrayList");
                alias(m);
                add(m, "safe");
                m.visitVarInsn(Opcodes.ALOAD, 5);
                push(m, null);
                m.visitMethodInsn(Opcodes.INVOKEINTERFACE, "java/util/List", "add", "(" + OBJECT + ")Z", true);
                m.visitInsn(Opcodes.POP);
                readList(m, read);
            }), "index " + index);
        }
    }

    @Test
    void aLambdaThatCapturesTheContainerIsAnEscape() {
        org.objectweb.asm.Handle factory = new org.objectweb.asm.Handle(Opcodes.H_INVOKESTATIC, "java/lang/invoke/LambdaMetafactory", "metafactory",
                "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/invoke/MethodType;Ljava/lang/invoke/MethodType;"
                        + "Ljava/lang/invoke/MethodHandle;Ljava/lang/invoke/MethodType;)Ljava/lang/invoke/CallSite;", false);
        org.objectweb.asm.Handle body = new org.objectweb.asm.Handle(Opcodes.H_INVOKESTATIC, "x/Gen", "lambda$0", "(Ljava/util/List;)V", false);
        assertEquals(false, flows(m -> {
            create(m, "java/util/ArrayList");
            add(m, null);
            m.visitVarInsn(Opcodes.ALOAD, 4);
            m.visitInvokeDynamicInsn("run", "(Ljava/util/List;)Ljava/lang/Runnable;", factory, org.objectweb.asm.Type.getMethodType("()V"), body,
                    org.objectweb.asm.Type.getMethodType("()V"));
            m.visitInsn(Opcodes.POP);
            readList(m, 0);
        }));
    }

    @Test
    void stackShufflingThatCouldHideAnOperationFallsBack() {
        // list = [param]; remove(0) is hidden behind a swap pair: the list is really empty, and reading element 0 must not name the parameter
        assertEquals(false, flows(m -> {
            create(m, "java/util/ArrayList");
            add(m, null);
            m.visitVarInsn(Opcodes.ALOAD, 4);
            m.visitInsn(Opcodes.ICONST_0);
            m.visitInsn(Opcodes.SWAP);
            m.visitInsn(Opcodes.SWAP);
            m.visitMethodInsn(Opcodes.INVOKEINTERFACE, "java/util/List", "remove", "(I)" + OBJECT, true);
            m.visitInsn(Opcodes.POP);
            readList(m, 0);
        }));
    }

    @Test
    void aSafeElementAndATaintedOneAreToldApartInTheSameList() {
        for (int index = 0; index < 3; index++) {
            int read = index;
            assertEquals(index == 1, flows(m -> {
                create(m, "java/util/ArrayList");
                add(m, "a");
                add(m, null);
                add(m, "c");
                readList(m, read);
            }), "index " + index);
        }
    }
}
