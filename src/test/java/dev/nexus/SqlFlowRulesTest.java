package dev.nexus;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.nexus.bytecode.ClassFileParser;
import dev.nexus.bytecode.ParseBudget;
import dev.nexus.bytecode.ParsedClass;
import dev.nexus.bytecode.SqlFlowPass;
import dev.nexus.domain.ClassOrigin;
import dev.nexus.domain.FlowRules;
import dev.nexus.domain.SqlFlow;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/** Rules declared by the user add inputs, SQL sinks and propagators to the built-in tables. */
class SqlFlowRulesTest {

    private static final String STRING = "Ljava/lang/String;";

    static byte[] generate(String descriptor, Consumer<MethodVisitor> body) {
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS | ClassWriter.COMPUTE_FRAMES);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "x/Gen", null, "java/lang/Object", null);
        MethodVisitor m = writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "m", descriptor, null, null);
        m.visitCode();
        body.accept(m);
        m.visitInsn(Opcodes.RETURN);
        m.visitMaxs(0, 0);
        m.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static List<SqlFlow> flows(byte[] bytes, FlowRules rules) {
        ParsedClass parsed = new ClassFileParser(rules).parse(bytes, "x/Gen.class", ClassOrigin.APPLICATION, null,
                s -> false, new ParseBudget(100_000, 100_000));
        return SqlFlowPass.complete(List.of(parsed)).get(0).sqlFlows();
    }

    private static FlowRules inputs(String kind) {
        return new FlowRules(List.of(new FlowRules.InputRule("x.Web", Set.of("param"), kind)), List.of(), List.of(),
                null);
    }

    /** {@code m(Statement st, x.Web web)} executes {@code web.param("a")}. */
    private static byte[] webInput() {
        return generate("(Ljava/sql/Statement;Lx/Web;)V", m -> {
            m.visitVarInsn(Opcodes.ALOAD, 0);
            m.visitVarInsn(Opcodes.ALOAD, 1);
            m.visitLdcInsn("a");
            m.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "x/Web", "param", "(" + STRING + ")" + STRING, false);
            m.visitMethodInsn(Opcodes.INVOKEINTERFACE, "java/sql/Statement", "execute", "(" + STRING + ")Z", true);
            m.visitInsn(Opcodes.POP);
        });
    }

    @Test
    void aDeclaredInputMakesTheReturnedValueASource() {
        assertEquals(List.of(), flows(webInput(), FlowRules.none()));
        List<SqlFlow> flows = flows(webInput(), inputs("INPUT_API"));
        assertEquals(1, flows.size());
        assertEquals("INPUT_API", flows.get(0).sources().get(0).kind());
        assertEquals("x.Web.param", flows.get(0).sources().get(0).detail());
    }

    @Test
    void theKindOfADeclaredInputIsKept() {
        assertEquals("ENVIRONMENT", flows(webInput(), inputs("ENVIRONMENT")).get(0).sources().get(0).kind());
        assertEquals("DATABASE", flows(webInput(), inputs("DATABASE")).get(0).sources().get(0).kind());
    }

    /** {@code m(x.Db db, BufferedReader r)} calls {@code db.run(r.readLine(), "k")} or {@code db.run("k", r.readLine())}. */
    private static byte[] dbCall(boolean inputFirst) {
        return generate("(Lx/Db;Ljava/io/BufferedReader;)V", m -> {
            m.visitVarInsn(Opcodes.ALOAD, 0);
            if (inputFirst) {
                readLine(m);
                m.visitLdcInsn("k");
            } else {
                m.visitLdcInsn("k");
                readLine(m);
            }
            m.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "x/Db", "run", "(" + STRING + STRING + ")V", false);
        });
    }

    private static void readLine(MethodVisitor m) {
        m.visitVarInsn(Opcodes.ALOAD, 1);
        m.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/io/BufferedReader", "readLine", "()" + STRING, false);
    }

    private static FlowRules sink(Integer argument) {
        return new FlowRules(List.of(), List.of(new FlowRules.SinkRule("x.Db", Set.of("run"), argument)), List.of(),
                null);
    }

    @Test
    void aDeclaredSinkUsesTheFirstStringArgumentWhenNoIndexIsGiven() {
        assertEquals(List.of(), flows(dbCall(true), FlowRules.none()));
        assertEquals(1, flows(dbCall(true), sink(null)).size());
        assertEquals(List.of(), flows(dbCall(false), sink(null)));
        assertEquals(1, flows(dbCall(false), sink(1)).size());
    }

    @Test
    void aDeclaredSinkUsesTheGivenArgumentIndex() {
        assertEquals(1, flows(dbCall(false), sink(1)).size());
        assertEquals(List.of(), flows(dbCall(true), sink(1)));
        assertEquals(1, flows(dbCall(true), sink(0)).size());
    }

    @Test
    void anIndexBeyondTheArgumentsOfTheCallIsNotASink() {
        assertEquals(List.of(), flows(dbCall(true), sink(5)));
        assertEquals(List.of(), flows(dbCall(true), sink(2)));
        assertEquals(1, flows(dbCall(false), sink(1)).size());
    }

    @Test
    void aDeclaredPropagatorCarriesTheOriginOfItsArguments() {
        byte[] decode = generate("(Ljava/sql/Statement;Ljava/io/BufferedReader;)V", m -> {
            m.visitVarInsn(Opcodes.ALOAD, 0);
            readLine(m);
            m.visitMethodInsn(Opcodes.INVOKESTATIC, "x/Codec", "decode", "(" + STRING + ")" + STRING, false);
            m.visitMethodInsn(Opcodes.INVOKEINTERFACE, "java/sql/Statement", "execute", "(" + STRING + ")Z", true);
            m.visitInsn(Opcodes.POP);
        });
        FlowRules rules = new FlowRules(List.of(), List.of(),
                List.of(new FlowRules.PropagatorRule("x.Codec", Set.of("decode"))), null);
        assertEquals(List.of(), flows(decode, FlowRules.none()));
        assertEquals(1, flows(decode, rules).size());
    }

    @Test
    void rulesForOtherMethodsOrOwnersChangeNothing() {
        FlowRules other = new FlowRules(List.of(new FlowRules.InputRule("x.Web", Set.of("other"), "INPUT_API"),
                new FlowRules.InputRule("x.Else", Set.of("param"), "INPUT_API")), List.of(), List.of(), null);
        assertEquals(List.of(), flows(webInput(), other));
        assertEquals(1, flows(webInput(), inputs("INPUT_API")).size());
    }

    /** {@code wrap(Web)} returns {@code web.param("a")}; {@code m(Statement, Web)} executes {@code wrap(web)}. */
    private static byte[] wrapped() {
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS | ClassWriter.COMPUTE_FRAMES);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "x/Gen", null, "java/lang/Object", null);
        MethodVisitor wrap = writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "wrap",
                "(Lx/Web;)" + STRING, null, null);
        wrap.visitCode();
        wrap.visitVarInsn(Opcodes.ALOAD, 0);
        wrap.visitLdcInsn("a");
        wrap.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "x/Web", "param", "(" + STRING + ")" + STRING, false);
        wrap.visitInsn(Opcodes.ARETURN);
        wrap.visitMaxs(0, 0);
        wrap.visitEnd();
        MethodVisitor m = writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "m",
                "(Ljava/sql/Statement;Lx/Web;)V", null, null);
        m.visitCode();
        m.visitVarInsn(Opcodes.ALOAD, 0);
        m.visitVarInsn(Opcodes.ALOAD, 1);
        m.visitMethodInsn(Opcodes.INVOKESTATIC, "x/Gen", "wrap", "(Lx/Web;)" + STRING, false);
        m.visitMethodInsn(Opcodes.INVOKEINTERFACE, "java/sql/Statement", "execute", "(" + STRING + ")Z", true);
        m.visitInsn(Opcodes.POP);
        m.visitInsn(Opcodes.RETURN);
        m.visitMaxs(0, 0);
        m.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    @Test
    void aDeclaredInputIsFollowedThroughAReturnedValue() {
        assertEquals(List.of(), flows(wrapped(), FlowRules.none()));
        List<SqlFlow> flows = flows(wrapped(), inputs("INPUT_API"));
        assertEquals(1, flows.size());
        assertEquals("m", flows.get(0).method().name());
    }

    /** {@code run(Db, String)} sends its text to a declared sink; {@code caller(Db, BufferedReader)} passes input. */
    private static byte[] viaHelper() {
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS | ClassWriter.COMPUTE_FRAMES);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "x/Gen", null, "java/lang/Object", null);
        MethodVisitor run = writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "run",
                "(Lx/Db;" + STRING + ")V", null, null);
        run.visitCode();
        run.visitVarInsn(Opcodes.ALOAD, 0);
        run.visitVarInsn(Opcodes.ALOAD, 1);
        run.visitLdcInsn("k");
        run.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "x/Db", "run", "(" + STRING + STRING + ")V", false);
        run.visitInsn(Opcodes.RETURN);
        run.visitMaxs(0, 0);
        run.visitEnd();
        MethodVisitor caller = writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "caller",
                "(Lx/Db;Ljava/io/BufferedReader;)V", null, new String[] {"java/io/IOException"});
        caller.visitCode();
        caller.visitVarInsn(Opcodes.ALOAD, 0);
        caller.visitVarInsn(Opcodes.ALOAD, 1);
        caller.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/io/BufferedReader", "readLine", "()" + STRING, false);
        caller.visitMethodInsn(Opcodes.INVOKESTATIC, "x/Gen", "run", "(Lx/Db;" + STRING + ")V", false);
        caller.visitInsn(Opcodes.RETURN);
        caller.visitMaxs(0, 0);
        caller.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    @Test
    void aDeclaredSinkEntersTheSinkSummaryAndTheFindingMovesToTheCallerThatPassesInput() {
        assertEquals(List.of(), flows(viaHelper(), FlowRules.none()));
        List<SqlFlow> flows = flows(viaHelper(), sink(null));
        assertEquals(1, flows.size());
        assertEquals("caller", flows.get(0).method().name());
        assertEquals(true, flows.get(0).viaHelper());
    }
}
