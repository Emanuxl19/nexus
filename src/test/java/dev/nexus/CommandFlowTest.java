package dev.nexus;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.nexus.analysis.FindingFactory;
import dev.nexus.analysis.SqlInjectionAnalyzer;
import dev.nexus.bytecode.ClassFileParser;
import dev.nexus.bytecode.ParseBudget;
import dev.nexus.bytecode.ParsedClass;
import dev.nexus.bytecode.SqlFlowPass;
import dev.nexus.domain.ClassOrigin;
import dev.nexus.domain.Finding;
import dev.nexus.domain.SqlFlow;
import java.util.List;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/** A value that reaches the command of {@code Runtime.exec} or {@code ProcessBuilder}, also inside arrays and lists. */
class CommandFlowTest {

    private static final String STRING = "Ljava/lang/String;";
    private static final String ARRAY = "[Ljava/lang/String;";

    private static List<SqlFlow> flows(String descriptor, Consumer<MethodVisitor> body) {
        byte[] bytes = SqlFlowRulesTest.generate(descriptor, body);
        ParsedClass parsed = new ClassFileParser().parse(bytes, "x/Gen.class", ClassOrigin.APPLICATION, null,
                s -> false, new ParseBudget(100_000, 100_000));
        return SqlFlowPass.complete(List.of(parsed)).get(0).sqlFlows();
    }

    private static void runtime(MethodVisitor m) {
        m.visitMethodInsn(Opcodes.INVOKESTATIC, "java/lang/Runtime", "getRuntime", "()Ljava/lang/Runtime;", false);
    }

    private static void exec(MethodVisitor m, String descriptor) {
        m.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/Runtime", "exec", descriptor, false);
        m.visitInsn(Opcodes.POP);
    }

    /** A new String[] with the given elements; {@code null} stands for the parameter in slot 0. */
    private static void array(MethodVisitor m, String... elements) {
        m.visitLdcInsn(elements.length);
        m.visitTypeInsn(Opcodes.ANEWARRAY, "java/lang/String");
        for (int i = 0; i < elements.length; i++) {
            m.visitInsn(Opcodes.DUP);
            m.visitLdcInsn(i);
            if (elements[i] == null) {
                m.visitVarInsn(Opcodes.ALOAD, 0);
            } else {
                m.visitLdcInsn(elements[i]);
            }
            m.visitInsn(Opcodes.AASTORE);
        }
    }

    @Test
    void aParameterThatBecomesTheCommandStringIsACommandFlow() {
        List<SqlFlow> flows = flows("(" + STRING + ")V", m -> {
            runtime(m);
            m.visitVarInsn(Opcodes.ALOAD, 0);
            exec(m, "(" + STRING + ")Ljava/lang/Process;");
        });
        assertEquals(1, flows.size());
        assertEquals(SqlFlow.COMMAND, flows.get(0).family());
        assertEquals("java.lang.Runtime", flows.get(0).sinkOwner());
        assertEquals("exec", flows.get(0).sinkName());
        assertEquals(List.of(), flows("()V", m -> {
            runtime(m);
            m.visitLdcInsn("ls");
            exec(m, "(" + STRING + ")Ljava/lang/Process;");
        }));
    }

    @Test
    void aParameterInsideTheCommandArrayIsACommandFlowAndConstantsAreNot() {
        assertEquals(1, flows("(" + STRING + ")V", m -> {
            runtime(m);
            array(m, "sh", "-c", null);
            exec(m, "(" + ARRAY + ")Ljava/lang/Process;");
        }).size());
        assertEquals(List.of(), flows("(" + STRING + ")V", m -> {
            runtime(m);
            array(m, "sh", "-c", "ls");
            exec(m, "(" + ARRAY + ")Ljava/lang/Process;");
        }));
    }

    @Test
    void anArrayKeptInALocalVariableIsFollowedToItsElements() {
        assertEquals(1, flows("(" + STRING + ")V", m -> {
            array(m, (String) null);
            m.visitVarInsn(Opcodes.ASTORE, 1);
            runtime(m);
            m.visitVarInsn(Opcodes.ALOAD, 1);
            exec(m, "(" + ARRAY + ")Ljava/lang/Process;");
        }).size());
    }

    @Test
    void theEnvironmentOfExecIsACommandDestinationToo() {
        List<SqlFlow> env = flows("(" + STRING + ")V", m -> {
            runtime(m);
            m.visitLdcInsn("ls");
            array(m, (String) null);
            exec(m, "(" + STRING + ARRAY + ")Ljava/lang/Process;");
        });
        assertEquals(1, env.size());
        assertEquals(List.of(), flows("(" + STRING + ")V", m -> {
            runtime(m);
            m.visitLdcInsn("ls");
            array(m, "Foo=bar");
            exec(m, "(" + STRING + ARRAY + ")Ljava/lang/Process;");
        }));
    }

    @Test
    void theDirectoryArgumentOfExecIsNotACommand() {
        assertEquals(List.of(), flows("(Ljava/io/File;)V", m -> {
            runtime(m);
            m.visitLdcInsn("ls");
            array(m, "Foo=bar");
            m.visitVarInsn(Opcodes.ALOAD, 0);
            exec(m, "(" + STRING + ARRAY + "Ljava/io/File;)Ljava/lang/Process;");
        }));
    }

    private static void processBuilderOf(MethodVisitor m, String descriptor, Consumer<MethodVisitor> argument) {
        m.visitTypeInsn(Opcodes.NEW, "java/lang/ProcessBuilder");
        m.visitInsn(Opcodes.DUP);
        argument.accept(m);
        m.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/ProcessBuilder", "<init>", descriptor, false);
        m.visitInsn(Opcodes.POP);
    }

    /** {@code List l = new ArrayList(); l.add("sh"); l.add(second)} left in slot 1, {@code null} meaning the parameter. */
    private static void list(MethodVisitor m, String second) {
        list(m, second, 1);
    }

    private static void list(MethodVisitor m, String second, int slot) {
        m.visitTypeInsn(Opcodes.NEW, "java/util/ArrayList");
        m.visitInsn(Opcodes.DUP);
        m.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/util/ArrayList", "<init>", "()V", false);
        m.visitVarInsn(Opcodes.ASTORE, slot);
        for (String element : new String[] {"sh", second}) {
            m.visitVarInsn(Opcodes.ALOAD, slot);
            if (element == null) {
                m.visitVarInsn(Opcodes.ALOAD, 0);
            } else {
                m.visitLdcInsn(element);
            }
            m.visitMethodInsn(Opcodes.INVOKEINTERFACE, "java/util/List", "add", "(Ljava/lang/Object;)Z", true);
            m.visitInsn(Opcodes.POP);
        }
    }

    @Test
    void aParameterAddedToTheListOfAProcessBuilderIsACommandFlow() {
        List<SqlFlow> flows = flows("(" + STRING + ")V", m -> {
            list(m, null);
            processBuilderOf(m, "(Ljava/util/List;)V", a -> a.visitVarInsn(Opcodes.ALOAD, 1));
        });
        assertEquals(1, flows.size());
        assertEquals(SqlFlow.COMMAND, flows.get(0).family());
        assertEquals("java.lang.ProcessBuilder", flows.get(0).sinkOwner());
        assertEquals("<init>", flows.get(0).sinkName());
        assertEquals(List.of(), flows("(" + STRING + ")V", m -> {
            list(m, "ls");
            processBuilderOf(m, "(Ljava/util/List;)V", a -> a.visitVarInsn(Opcodes.ALOAD, 1));
        }));
    }

    @Test
    void aVarargsProcessBuilderTakesItsArrayElements() {
        assertEquals(1, flows("(" + STRING + ")V", m -> processBuilderOf(m, "(" + ARRAY + ")V", a -> array(a, "sh", null)))
                .size());
        assertEquals(List.of(), flows("(" + STRING + ")V",
                m -> processBuilderOf(m, "(" + ARRAY + ")V", a -> array(a, "sh", "ls"))));
    }

    @Test
    void theCommandMethodOfAProcessBuilderIsADestination() {
        for (boolean tainted : List.of(true, false)) {
            List<SqlFlow> flows = flows("(" + STRING + "Ljava/lang/ProcessBuilder;)V", m -> {
                list(m, tainted ? null : "ls", 2);
                m.visitVarInsn(Opcodes.ALOAD, 1);
                m.visitVarInsn(Opcodes.ALOAD, 2);
                m.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/ProcessBuilder", "command",
                        "(Ljava/util/List;)Ljava/lang/ProcessBuilder;", false);
                m.visitInsn(Opcodes.POP);
            });
            assertEquals(tainted ? 1 : 0, flows.size());
        }
    }

    @Test
    void anArrayOfAnotherKindIsNotFollowedAndAPathVarargsIsNow() {
        // Paths.get("base", new String[] {parameter}) : the second argument is a String[] whose element is tainted
        List<SqlFlow> flows = flows("(" + STRING + ")V", m -> {
            m.visitLdcInsn("base");
            array(m, (String) null);
            m.visitMethodInsn(Opcodes.INVOKESTATIC, "java/nio/file/Paths", "get",
                    "(" + STRING + ARRAY + ")Ljava/nio/file/Path;", false);
            m.visitInsn(Opcodes.POP);
        });
        assertEquals(1, flows.size());
        assertEquals(SqlFlow.PATH, flows.get(0).family());
    }

    private static byte[] viaHelper() {
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS | ClassWriter.COMPUTE_FRAMES);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "x/Gen", null, "java/lang/Object", null);
        MethodVisitor run = writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "run", "(" + STRING + ")V",
                null, new String[] {"java/io/IOException"});
        run.visitCode();
        array(run, "sh", null);
        run.visitVarInsn(Opcodes.ASTORE, 1);
        runtime(run);
        run.visitVarInsn(Opcodes.ALOAD, 1);
        exec(run, "(" + ARRAY + ")Ljava/lang/Process;");
        run.visitInsn(Opcodes.RETURN);
        run.visitMaxs(0, 0);
        run.visitEnd();
        MethodVisitor caller = writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "caller",
                "(Ljava/io/BufferedReader;)V", null, new String[] {"java/io/IOException"});
        caller.visitCode();
        caller.visitVarInsn(Opcodes.ALOAD, 0);
        caller.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/io/BufferedReader", "readLine", "()" + STRING, false);
        caller.visitMethodInsn(Opcodes.INVOKESTATIC, "x/Gen", "run", "(" + STRING + ")V", false);
        caller.visitInsn(Opcodes.RETURN);
        caller.visitMaxs(0, 0);
        caller.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    @Test
    void aHelperThatRunsACommandFromAnArrayMovesTheFindingToTheCaller() {
        ParsedClass parsed = new ClassFileParser().parse(viaHelper(), "x/Gen.class", ClassOrigin.APPLICATION, null,
                s -> false, new ParseBudget(100_000, 100_000));
        List<SqlFlow> flows = SqlFlowPass.complete(List.of(parsed)).get(0).sqlFlows();
        assertEquals(1, flows.size());
        assertEquals("caller", flows.get(0).method().name());
        assertEquals(SqlFlow.COMMAND, flows.get(0).family());
        assertTrue(flows.get(0).viaHelper());
    }

    @Test
    void aCommandFlowBecomesACommandInjectionCandidateWithItsOwnLimitation() {
        List<SqlFlow> flows = flows("(" + STRING + ")V", m -> {
            runtime(m);
            m.visitVarInsn(Opcodes.ALOAD, 0);
            exec(m, "(" + STRING + ")Ljava/lang/Process;");
        });
        List<Finding> findings = new SqlInjectionAnalyzer().analyze(flows, new FindingFactory("0".repeat(64)));
        assertEquals(1, findings.size());
        assertEquals(Finding.COMMAND_INJECTION_CANDIDATE, findings.get(0).kind());
        assertEquals("java.lang.Runtime#exec", findings.get(0).value().get("sink"));
        assertTrue(findings.get(0).limitations().stream().anyMatch(l -> l.contains("Escaping")));
    }

    /** {@code String[] a = {"x"}} or a list holding the parameter, then {@code exec(new String[] {read})}. */
    private static List<SqlFlow> elementRead(boolean fromList, boolean storedValueIsTheParameter) {
        return flows("(" + STRING + ")V", m -> {
            if (fromList) {
                list(m, storedValueIsTheParameter ? null : "ls", 2);
            } else {
                array(m, storedValueIsTheParameter ? null : "ls");
                m.visitVarInsn(Opcodes.ASTORE, 2);
            }
            runtime(m);
            m.visitLdcInsn(1);
            m.visitTypeInsn(Opcodes.ANEWARRAY, "java/lang/String");
            m.visitInsn(Opcodes.DUP);
            m.visitInsn(Opcodes.ICONST_0);
            m.visitVarInsn(Opcodes.ALOAD, 2);
            m.visitInsn(Opcodes.ICONST_1);
            if (fromList) {
                m.visitMethodInsn(Opcodes.INVOKEINTERFACE, "java/util/List", "get", "(I)Ljava/lang/Object;", true);
                m.visitTypeInsn(Opcodes.CHECKCAST, "java/lang/String");
            } else {
                m.visitInsn(Opcodes.AALOAD);
            }
            m.visitInsn(Opcodes.AASTORE);
            exec(m, "(" + ARRAY + ")Ljava/lang/Process;");
        });
    }

    @Test
    void anElementReadIsExactForAListAndStillInexactForAnArrayInsideACommandArray() {
        // the destination array is followed for its elements, but an element read from another container is not a store
        // a list built in a straight line has a known state (ADR 0027): element 1 is exactly the parameter
        List<SqlFlow> exact = elementRead(true, true);
        assertEquals(1, exact.size());
        assertEquals("parameter 1 java.lang.String", exact.get(0).sources().get(0).detail());
        assertEquals(List.of(), elementRead(false, true));
        assertEquals(List.of(), elementRead(true, false));
        assertEquals(List.of(), elementRead(false, false));
    }

    @Test
    void theSameArrayHoldingTheParameterIsFollowedWhenItIsTheDestinationItself() {
        assertEquals(1, flows("(" + STRING + ")V", m -> {
            array(m, (String) null);
            m.visitVarInsn(Opcodes.ASTORE, 2);
            runtime(m);
            m.visitVarInsn(Opcodes.ALOAD, 2);
            exec(m, "(" + ARRAY + ")Ljava/lang/Process;");
        }).size());
    }

    @Test
    void aListThatMayBeAParameterOrANewListStillFollowsWhatIsAddedToTheNewOne() {
        // m(boolean c, List p, String s): l = new ArrayList(); if (c) l = p; l.add(s); new ProcessBuilder(l)
        List<SqlFlow> flows = flows("(ZLjava/util/List;" + STRING + ")V", m -> {
            m.visitTypeInsn(Opcodes.NEW, "java/util/ArrayList");
            m.visitInsn(Opcodes.DUP);
            m.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/util/ArrayList", "<init>", "()V", false);
            m.visitVarInsn(Opcodes.ASTORE, 4);
            org.objectweb.asm.Label skip = new org.objectweb.asm.Label();
            m.visitVarInsn(Opcodes.ILOAD, 0);
            m.visitJumpInsn(Opcodes.IFEQ, skip);
            m.visitVarInsn(Opcodes.ALOAD, 1);
            m.visitVarInsn(Opcodes.ASTORE, 4);
            m.visitLabel(skip);
            m.visitVarInsn(Opcodes.ALOAD, 4);
            m.visitVarInsn(Opcodes.ALOAD, 2);
            m.visitMethodInsn(Opcodes.INVOKEINTERFACE, "java/util/List", "add", "(Ljava/lang/Object;)Z", true);
            m.visitInsn(Opcodes.POP);
            processBuilderOf(m, "(Ljava/util/List;)V", a -> a.visitVarInsn(Opcodes.ALOAD, 4));
        });
        assertEquals(1, flows.size());
        assertTrue(flows.get(0).sources().stream().anyMatch(source -> source.detail().startsWith("parameter 3 ")));
    }

    /** {@code new <list>(); list.add(parameter)} through the given owner and invocation, then a ProcessBuilder over it. */
    private static List<SqlFlow> listThrough(String created, String owner, int opcode) {
        return flows("(" + STRING + ")V", m -> {
            m.visitTypeInsn(Opcodes.NEW, created);
            m.visitInsn(Opcodes.DUP);
            m.visitMethodInsn(Opcodes.INVOKESPECIAL, created, "<init>", "()V", false);
            m.visitVarInsn(Opcodes.ASTORE, 1);
            m.visitVarInsn(Opcodes.ALOAD, 1);
            m.visitVarInsn(Opcodes.ALOAD, 0);
            m.visitMethodInsn(opcode, owner, "add", "(Ljava/lang/Object;)Z", opcode == Opcodes.INVOKEINTERFACE);
            m.visitInsn(Opcodes.POP);
            processBuilderOf(m, "(Ljava/util/List;)V", a -> a.visitVarInsn(Opcodes.ALOAD, 1));
        });
    }

    @Test
    void aValueAddedThroughAnyOwnerOfTheListIsFollowed() {
        assertEquals(1, listThrough("java/util/ArrayList", "java/util/ArrayList", Opcodes.INVOKEVIRTUAL).size());
        assertEquals(1, listThrough("java/util/LinkedList", "java/util/LinkedList", Opcodes.INVOKEVIRTUAL).size());
        assertEquals(1, listThrough("java/util/ArrayList", "java/util/Collection", Opcodes.INVOKEINTERFACE).size());
        assertEquals(List.of(), listThrough("java/util/ArrayList", "java/util/Set", Opcodes.INVOKEINTERFACE));
    }

    @Test
    void aValueStoredInAnotherContainerDoesNotReachTheCommand() {
        // the command list is clean; the parameter goes into a second list that never reaches the process builder
        assertEquals(List.of(), flows("(" + STRING + ")V", m -> {
            list(m, "ls", 1);
            list(m, null, 2);
            processBuilderOf(m, "(Ljava/util/List;)V", a -> a.visitVarInsn(Opcodes.ALOAD, 1));
        }));
        // the same for arrays
        assertEquals(List.of(), flows("(" + STRING + ")V", m -> {
            array(m, "safe");
            m.visitVarInsn(Opcodes.ASTORE, 1);
            array(m, (String) null);
            m.visitVarInsn(Opcodes.ASTORE, 2);
            runtime(m);
            m.visitVarInsn(Opcodes.ALOAD, 1);
            exec(m, "(" + ARRAY + ")Ljava/lang/Process;");
        }));
    }

    @Test
    void aListThatArrivesAsAParameterIsAParameterSourceNotAListOfKnownContents() {
        List<SqlFlow> flows = flows("(Ljava/util/List;)V",
                m -> processBuilderOf(m, "(Ljava/util/List;)V", a -> a.visitVarInsn(Opcodes.ALOAD, 0)));
        assertEquals(1, flows.size());
        assertEquals(SqlFlow.FlowSource.PARAMETER, flows.get(0).sources().get(0).kind());
    }
}
