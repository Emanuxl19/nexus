package dev.nexus;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.nexus.bytecode.ClassFileParser;
import dev.nexus.bytecode.ParseBudget;
import dev.nexus.bytecode.ParsedClass;
import dev.nexus.bytecode.SqlFlowPass;
import dev.nexus.domain.ClassOrigin;
import dev.nexus.domain.SqlFlow;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * A text field that the request framework fills through a setter is an input. The class built here has a field {@code q},
 * a {@code setQ(String)} that stores its parameter in it, and a method {@code run(Statement)} that executes the field.
 */
class FrameworkBoundFieldsTest {

    private static final String STRING = "Ljava/lang/String;";
    private static final String STRUTS_ACTION_SUPPORT = "com/opensymphony/xwork2/ActionSupport";

    /** {@code setterDescriptor} lets a test change the parameter type of the setter; {@code setterName} its name. */
    private static byte[] action(String name, String superName, String[] interfaces, String setterName,
            String setterDescriptor, boolean readsField) {
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS | ClassWriter.COMPUTE_FRAMES);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, name, null, superName, interfaces);
        writer.visitField(Opcodes.ACC_PRIVATE, "q", STRING, null, null).visitEnd();
        MethodVisitor set = writer.visitMethod(Opcodes.ACC_PUBLIC, setterName, setterDescriptor, null, null);
        set.visitCode();
        if (setterDescriptor.equals("(" + STRING + ")V")) {
            set.visitVarInsn(Opcodes.ALOAD, 0);
            set.visitVarInsn(Opcodes.ALOAD, 1);
            set.visitFieldInsn(Opcodes.PUTFIELD, name, "q", STRING);
        }
        set.visitInsn(Opcodes.RETURN);
        set.visitMaxs(0, 0);
        set.visitEnd();
        if (readsField) {
            MethodVisitor run = writer.visitMethod(Opcodes.ACC_PUBLIC, "run", "(Ljava/sql/Statement;)V", null, null);
            run.visitCode();
            run.visitVarInsn(Opcodes.ALOAD, 1);
            run.visitVarInsn(Opcodes.ALOAD, 0);
            run.visitFieldInsn(Opcodes.GETFIELD, name, "q", STRING);
            run.visitMethodInsn(Opcodes.INVOKEINTERFACE, "java/sql/Statement", "execute", "(" + STRING + ")Z", true);
            run.visitInsn(Opcodes.POP);
            run.visitInsn(Opcodes.RETURN);
            run.visitMaxs(0, 0);
            run.visitEnd();
        }
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static byte[] action(String name, String superName, String... interfaces) {
        return action(name, superName, interfaces, "setQ", "(" + STRING + ")V", true);
    }

    private static List<SqlFlow> flows(byte[]... classes) {
        List<ParsedClass> parsed = new ArrayList<>();
        ClassFileParser parser = new ClassFileParser();
        for (int i = 0; i < classes.length; i++) {
            parsed.add(parser.parse(classes[i], "x/C" + i + ".class", ClassOrigin.APPLICATION, null, s -> false,
                    new ParseBudget(100_000, 100_000)));
        }
        List<SqlFlow> found = new ArrayList<>();
        for (ParsedClass item : SqlFlowPass.complete(parsed)) {
            found.addAll(item.sqlFlows());
        }
        return found;
    }

    @Test
    void aFieldSetByAStrutsActionIsAnInput() {
        List<SqlFlow> flows = flows(action("x/Action", STRUTS_ACTION_SUPPORT));
        assertEquals(1, flows.size());
        assertEquals(SqlFlow.FlowSource.INPUT_API, flows.get(0).sources().get(0).kind());
        assertEquals("framework property x.Action.q", flows.get(0).sources().get(0).detail());
    }

    @Test
    void theSameClassThatIsNotBoundToTheRequestHasNoInput() {
        assertEquals(List.of(), flows(action("x/Plain", "java/lang/Object")));
    }

    @Test
    void aClassBoundThroughASuperclassOfTheArtifactIsBound() {
        byte[] base = action("x/Base", STRUTS_ACTION_SUPPORT, new String[0], "setOther", "(I)V", false);
        List<SqlFlow> flows = flows(base, action("x/Child", "x/Base"));
        assertEquals(1, flows.size());
        assertEquals("x.Child", flows.get(0).method().className());
        // the order in which the classes are read does not matter
        assertEquals(1, flows(action("x/Child", "x/Base"), base).size());
    }

    @Test
    void aClassBoundThroughAnInterfaceOrAStrutsOneFormIsBound() {
        assertEquals(1, flows(action("x/ByInterface", "java/lang/Object", "com/opensymphony/xwork2/Action")).size());
        assertEquals(1, flows(action("x/Form", "org/apache/struts/action/ActionForm")).size());
    }

    @Test
    void aSuperclassThatDoesNotReachTheFrameworkDoesNotBind() {
        byte[] base = action("x/Base", "java/lang/Object", new String[0], "setOther", "(I)V", false);
        assertEquals(List.of(), flows(base, action("x/Child", "x/Base")));
    }

    @Test
    void onlyASetterThatTakesATextAndWritesTheFieldCounts() {
        // a setter that takes an int does not store a text
        assertEquals(List.of(), flows(action("x/A", STRUTS_ACTION_SUPPORT, new String[0], "setQ", "(I)V", true)));
        // a method that is not named set... is not a property setter, even if it stores the field
        assertEquals(List.of(), flows(action("x/B", STRUTS_ACTION_SUPPORT, new String[0], "put", "(" + STRING + ")V", true)));
    }

    /** {@code getQ()} returns the field; {@code run(Statement)} executes {@code getQ()} instead of the field. */
    private static byte[] actionWithGetter(String name, String superName) {
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS | ClassWriter.COMPUTE_FRAMES);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, name, null, superName, null);
        writer.visitField(Opcodes.ACC_PRIVATE, "q", STRING, null, null).visitEnd();
        MethodVisitor set = writer.visitMethod(Opcodes.ACC_PUBLIC, "setQ", "(" + STRING + ")V", null, null);
        set.visitCode();
        set.visitVarInsn(Opcodes.ALOAD, 0);
        set.visitVarInsn(Opcodes.ALOAD, 1);
        set.visitFieldInsn(Opcodes.PUTFIELD, name, "q", STRING);
        set.visitInsn(Opcodes.RETURN);
        set.visitMaxs(0, 0);
        set.visitEnd();
        MethodVisitor get = writer.visitMethod(Opcodes.ACC_PUBLIC, "getQ", "()" + STRING, null, null);
        get.visitCode();
        get.visitVarInsn(Opcodes.ALOAD, 0);
        get.visitFieldInsn(Opcodes.GETFIELD, name, "q", STRING);
        get.visitInsn(Opcodes.ARETURN);
        get.visitMaxs(0, 0);
        get.visitEnd();
        MethodVisitor run = writer.visitMethod(Opcodes.ACC_PUBLIC, "run", "(Ljava/sql/Statement;)V", null, null);
        run.visitCode();
        run.visitVarInsn(Opcodes.ALOAD, 1);
        run.visitVarInsn(Opcodes.ALOAD, 0);
        run.visitMethodInsn(Opcodes.INVOKEVIRTUAL, name, "getQ", "()" + STRING, false);
        run.visitMethodInsn(Opcodes.INVOKEINTERFACE, "java/sql/Statement", "execute", "(" + STRING + ")Z", true);
        run.visitInsn(Opcodes.POP);
        run.visitInsn(Opcodes.RETURN);
        run.visitMaxs(0, 0);
        run.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    @Test
    void aPropertyReadThroughItsGetterIsAnInputToo() {
        List<SqlFlow> flows = flows(actionWithGetter("x/Action", STRUTS_ACTION_SUPPORT));
        assertEquals(1, flows.size());
        assertEquals("run", flows.get(0).method().name());
        assertEquals(List.of(), flows(actionWithGetter("x/Plain", "java/lang/Object")));
        // a getter in a class bound through a superclass of the artifact
        byte[] base = action("x/Base", STRUTS_ACTION_SUPPORT, new String[0], "setOther", "(I)V", false);
        assertEquals(1, flows(base, actionWithGetter("x/Child", "x/Base")).size());
    }

    /**
     * Fields {@code q} and {@code t}; {@code setterName(String)} stores the parameter or a constant in {@code q} and, when
     * asked, a constant in {@code t}; {@code run(Statement)} executes the field named by {@code readField}.
     */
    private static byte[] custom(String name, String superName, String[] interfaces, String setterName,
            boolean storesParameter, boolean storesConstantInT, String readField) {
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS | ClassWriter.COMPUTE_FRAMES);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, name, null, superName, interfaces);
        writer.visitField(Opcodes.ACC_PRIVATE, "q", STRING, null, null).visitEnd();
        writer.visitField(Opcodes.ACC_PRIVATE, "t", STRING, null, null).visitEnd();
        MethodVisitor set = writer.visitMethod(Opcodes.ACC_PUBLIC, setterName, "(" + STRING + ")V", null, null);
        set.visitCode();
        // a read of the other field before the store: a field instruction that is not the store
        set.visitVarInsn(Opcodes.ALOAD, 0);
        set.visitFieldInsn(Opcodes.GETFIELD, name, "t", STRING);
        set.visitInsn(Opcodes.POP);
        set.visitVarInsn(Opcodes.ALOAD, 0);
        if (storesParameter) {
            set.visitVarInsn(Opcodes.ALOAD, 1);
        } else {
            set.visitLdcInsn("const");
        }
        // a label (as a compiler may leave) sits between the load and the store
        set.visitLabel(new org.objectweb.asm.Label());
        set.visitFieldInsn(Opcodes.PUTFIELD, name, "q", STRING);
        if (storesConstantInT) {
            set.visitVarInsn(Opcodes.ALOAD, 0);
            set.visitLdcInsn("T");
            set.visitFieldInsn(Opcodes.PUTFIELD, name, "t", STRING);
        }
        set.visitInsn(Opcodes.RETURN);
        set.visitMaxs(0, 0);
        set.visitEnd();
        // a text getter of a field that is not a property: a String method that reads a field of its own class
        MethodVisitor getT = writer.visitMethod(Opcodes.ACC_PUBLIC, "getT", "()" + STRING, null, null);
        getT.visitCode();
        getT.visitVarInsn(Opcodes.ALOAD, 0);
        getT.visitFieldInsn(Opcodes.GETFIELD, name, "t", STRING);
        getT.visitInsn(Opcodes.ARETURN);
        getT.visitMaxs(0, 0);
        getT.visitEnd();
        MethodVisitor run = writer.visitMethod(Opcodes.ACC_PUBLIC, "run", "(Ljava/sql/Statement;)V", null, null);
        run.visitCode();
        run.visitVarInsn(Opcodes.ALOAD, 1);
        run.visitVarInsn(Opcodes.ALOAD, 0);
        run.visitFieldInsn(Opcodes.GETFIELD, name, readField, STRING);
        run.visitMethodInsn(Opcodes.INVOKEINTERFACE, "java/sql/Statement", "execute", "(" + STRING + ")Z", true);
        run.visitInsn(Opcodes.POP);
        run.visitInsn(Opcodes.RETURN);
        run.visitMaxs(0, 0);
        run.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static byte[] custom(String name, String superName, String setterName, boolean storesParameter,
            boolean storesConstantInT, String readField) {
        return custom(name, superName, new String[0], setterName, storesParameter, storesConstantInT, readField);
    }

    @Test
    void onlyTheFieldThatReceivesTheParameterIsAnInput() {
        // setQ(s): q = s; t = "T" -- the field q is an input, the field t is not
        assertEquals(1, flows(custom("x/A", STRUTS_ACTION_SUPPORT, "setQ", true, true, "q")).size());
        assertEquals(List.of(), flows(custom("x/B", STRUTS_ACTION_SUPPORT, "setQ", true, true, "t")));
        // a setter that stores a constant does not make the field an input
        assertEquals(List.of(), flows(custom("x/C", STRUTS_ACTION_SUPPORT, "setQ", false, false, "q")));
    }

    @Test
    void aMethodThatOnlyStartsWithSetIsNotAPropertySetter() {
        assertEquals(List.of(), flows(custom("x/D", STRUTS_ACTION_SUPPORT, "setup", true, false, "q")));
        assertEquals(List.of(), flows(custom("x/E", STRUTS_ACTION_SUPPORT, "set", true, false, "q")));
        assertEquals(1, flows(custom("x/F", STRUTS_ACTION_SUPPORT, "setQ", true, false, "q")).size());
    }

    private static byte[] bindingInterface(String name) {
        ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_INTERFACE | Opcodes.ACC_ABSTRACT, name, null,
                "java/lang/Object", new String[] {"com/opensymphony/xwork2/Action"});
        writer.visitEnd();
        return writer.toByteArray();
    }

    @Test
    void aClassThatImplementsAnInterfaceOfTheArtifactThatExtendsTheFrameworkIsBound() {
        byte[] impl = custom("x/Impl", "java/lang/Object", new String[] {"x/Binding"}, "setQ", true, false, "q");
        assertEquals(1, flows(bindingInterface("x/Binding"), impl).size());
        assertEquals(List.of(), flows(impl));
    }

    @Test
    void aCycleInTheHierarchyEndsAndBindsNothing() {
        assertEquals(List.of(), flows(custom("x/P", "x/Q", "setQ", true, false, "q"),
                custom("x/Q", "x/P", "setQ", true, false, "q")));
    }

    @Test
    void aSetterNeedsTheSetPrefixAndAClassReachingTheFrameworkTwiceIsBoundOnce() {
        assertEquals(List.of(), flows(custom("x/G", STRUTS_ACTION_SUPPORT, "storeQ", true, false, "q")));
        byte[] both = custom("x/Both", STRUTS_ACTION_SUPPORT, new String[] {"com/opensymphony/xwork2/Action"}, "setQ", true,
                false, "q");
        assertEquals(1, flows(both).size());
    }
}
