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

/** The same data flow reaches different kinds of destination: SQL, file paths and outgoing requests. */
class FlowFamilyTest {

    private static final String STRING = "Ljava/lang/String;";

    private static List<SqlFlow> flows(String descriptor, Consumer<MethodVisitor> body) {
        byte[] bytes = SqlFlowRulesTest.generate(descriptor, body);
        ParsedClass parsed = new ClassFileParser().parse(bytes, "x/Gen.class", ClassOrigin.APPLICATION, null,
                s -> false, new ParseBudget(100_000, 100_000));
        return SqlFlowPass.complete(List.of(parsed)).get(0).sqlFlows();
    }

    private static void newFile(MethodVisitor m, Consumer<MethodVisitor> argument) {
        m.visitTypeInsn(Opcodes.NEW, "java/io/File");
        m.visitInsn(Opcodes.DUP);
        argument.accept(m);
        m.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/io/File", "<init>", "(" + STRING + ")V", false);
        m.visitInsn(Opcodes.POP);
    }

    @Test
    void aParameterThatBecomesAFilePathIsAPathFlow() {
        List<SqlFlow> flows = flows("(" + STRING + ")V", m -> newFile(m, a -> a.visitVarInsn(Opcodes.ALOAD, 0)));
        assertEquals(1, flows.size());
        assertEquals(SqlFlow.PATH, flows.get(0).family());
        assertEquals("java.io.File", flows.get(0).sinkOwner());
        assertEquals("<init>", flows.get(0).sinkName());
    }

    @Test
    void aConstantPathIsNotAFlowButTheSameShapeWithAParameterIs() {
        assertEquals(List.of(), flows("()V", m -> newFile(m, a -> a.visitLdcInsn("/tmp/x"))));
        assertEquals(1, flows("(" + STRING + ")V", m -> newFile(m, a -> a.visitVarInsn(Opcodes.ALOAD, 0))).size());
    }

    @Test
    void aPrefixThatIsConstantDoesNotHideTheTaintedPart() {
        List<SqlFlow> flows = flows("(" + STRING + ")V", m -> newFile(m, a -> {
            a.visitLdcInsn("/data/");
            a.visitVarInsn(Opcodes.ALOAD, 0);
            a.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/String", "concat", "(" + STRING + ")" + STRING, false);
        }));
        assertEquals(1, flows.size());
        assertEquals(SqlFlow.PATH, flows.get(0).family());
    }

    @Test
    void everyStringArgumentOfAFileConstructorCounts() {
        List<SqlFlow> flows = flows("(" + STRING + ")V", m -> {
            m.visitTypeInsn(Opcodes.NEW, "java/io/File");
            m.visitInsn(Opcodes.DUP);
            m.visitLdcInsn("/data");
            m.visitVarInsn(Opcodes.ALOAD, 0);
            m.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/io/File", "<init>", "(" + STRING + STRING + ")V", false);
            m.visitInsn(Opcodes.POP);
        });
        assertEquals(1, flows.size());
        assertEquals(SqlFlow.PATH, flows.get(0).family());
    }

    @Test
    void otherFileClassesAndPathFactoriesAreDestinations() {
        for (String owner : List.of("java/io/FileInputStream", "java/io/FileOutputStream", "java/io/FileReader",
                "java/io/FileWriter")) {
            List<SqlFlow> flows = flows("(" + STRING + ")V", m -> {
                m.visitTypeInsn(Opcodes.NEW, owner);
                m.visitInsn(Opcodes.DUP);
                m.visitVarInsn(Opcodes.ALOAD, 0);
                m.visitMethodInsn(Opcodes.INVOKESPECIAL, owner, "<init>", "(" + STRING + ")V", false);
                m.visitInsn(Opcodes.POP);
            });
            assertEquals(1, flows.size(), owner);
            assertEquals(owner.replace('/', '.'), flows.get(0).sinkOwner());
            assertEquals(SqlFlow.PATH, flows.get(0).family());
        }
        assertEquals(1, flows("(" + STRING + ")V", m -> {
            m.visitVarInsn(Opcodes.ALOAD, 0);
            m.visitInsn(Opcodes.ICONST_0);
            m.visitTypeInsn(Opcodes.ANEWARRAY, "java/lang/String");
            m.visitMethodInsn(Opcodes.INVOKESTATIC, "java/nio/file/Paths", "get",
                    "(" + STRING + "[" + STRING + ")Ljava/nio/file/Path;", false);
            m.visitInsn(Opcodes.POP);
        }).size());
        List<SqlFlow> resolve = flows("(Ljava/nio/file/Path;" + STRING + ")V", m -> {
            m.visitVarInsn(Opcodes.ALOAD, 0);
            m.visitVarInsn(Opcodes.ALOAD, 1);
            m.visitMethodInsn(Opcodes.INVOKEINTERFACE, "java/nio/file/Path", "resolve",
                    "(" + STRING + ")Ljava/nio/file/Path;", true);
            m.visitInsn(Opcodes.POP);
        });
        assertEquals(1, resolve.size());
        assertEquals("resolve", resolve.get(0).sinkName());
    }

    @Test
    void aParameterThatBecomesAnAddressIsASsrfFlowAndOnlyTheFirstStringCounts() {
        List<SqlFlow> flows = flows("(" + STRING + ")V", m -> {
            m.visitTypeInsn(Opcodes.NEW, "java/net/URL");
            m.visitInsn(Opcodes.DUP);
            m.visitVarInsn(Opcodes.ALOAD, 0);
            m.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/net/URL", "<init>", "(" + STRING + ")V", false);
            m.visitInsn(Opcodes.POP);
        });
        assertEquals(1, flows.size());
        assertEquals(SqlFlow.SSRF, flows.get(0).family());
        assertEquals(1, flows("(" + STRING + ")V", m -> urlWithParts(m, false)).size());
        assertEquals(List.of(), flows("(" + STRING + ")V", m -> urlWithParts(m, true)));
        assertEquals(1, flows("(" + STRING + ")V", m -> {
            m.visitVarInsn(Opcodes.ALOAD, 0);
            m.visitMethodInsn(Opcodes.INVOKESTATIC, "java/net/URI", "create", "(" + STRING + ")Ljava/net/URI;",
                    false);
            m.visitInsn(Opcodes.POP);
        }).size());
    }

    /** {@code new URL(protocol, host, port, file)} with the parameter as the host, or as the protocol. */
    private static void urlWithParts(MethodVisitor m, boolean parameterIsProtocol) {
        m.visitTypeInsn(Opcodes.NEW, "java/net/URL");
        m.visitInsn(Opcodes.DUP);
        if (parameterIsProtocol) {
            m.visitVarInsn(Opcodes.ALOAD, 0);
            m.visitLdcInsn("h");
        } else {
            m.visitLdcInsn("http");
            m.visitVarInsn(Opcodes.ALOAD, 0);
        }
        m.visitInsn(Opcodes.ICONST_1);
        m.visitLdcInsn("/f");
        m.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/net/URL", "<init>",
                "(" + STRING + STRING + "I" + STRING + ")V", false);
        m.visitInsn(Opcodes.POP);
    }

    @Test
    void theModeOfARandomAccessFileIsNotAPath() {
        assertEquals(List.of(), flows("(" + STRING + ")V", m -> randomAccessFile(m, false)));
        assertEquals(1, flows("(" + STRING + ")V", m -> randomAccessFile(m, true)).size());
    }

    private static void randomAccessFile(MethodVisitor m, boolean parameterIsPath) {
        m.visitTypeInsn(Opcodes.NEW, "java/io/RandomAccessFile");
        m.visitInsn(Opcodes.DUP);
        if (parameterIsPath) {
            m.visitVarInsn(Opcodes.ALOAD, 0);
            m.visitLdcInsn("r");
        } else {
            m.visitLdcInsn("/x");
            m.visitVarInsn(Opcodes.ALOAD, 0);
        }
        m.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/io/RandomAccessFile", "<init>",
                "(" + STRING + STRING + ")V", false);
        m.visitInsn(Opcodes.POP);
    }

    @Test
    void aDatabaseCallStillGivesASqlFlow() {
        List<SqlFlow> flows = flows("(Ljava/sql/Statement;" + STRING + ")V", m -> {
            m.visitVarInsn(Opcodes.ALOAD, 0);
            m.visitVarInsn(Opcodes.ALOAD, 1);
            m.visitMethodInsn(Opcodes.INVOKEINTERFACE, "java/sql/Statement", "execute", "(" + STRING + ")Z", true);
            m.visitInsn(Opcodes.POP);
        });
        assertEquals(1, flows.size());
        assertEquals(SqlFlow.SQL, flows.get(0).family());
    }

    /** {@code run(String p)} opens a file; {@code caller(BufferedReader)} passes input; {@code sql(...)} the same for SQL. */
    private static byte[] viaHelpers() {
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS | ClassWriter.COMPUTE_FRAMES);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "x/Gen", null, "java/lang/Object", null);
        MethodVisitor open = writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "open",
                "(" + STRING + ")V", null, null);
        open.visitCode();
        newFile(open, a -> a.visitVarInsn(Opcodes.ALOAD, 0));
        open.visitInsn(Opcodes.RETURN);
        open.visitMaxs(0, 0);
        open.visitEnd();
        MethodVisitor caller = writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "caller",
                "(Ljava/io/BufferedReader;)V", null, new String[] {"java/io/IOException"});
        caller.visitCode();
        caller.visitVarInsn(Opcodes.ALOAD, 0);
        caller.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/io/BufferedReader", "readLine", "()" + STRING, false);
        caller.visitMethodInsn(Opcodes.INVOKESTATIC, "x/Gen", "open", "(" + STRING + ")V", false);
        caller.visitInsn(Opcodes.RETURN);
        caller.visitMaxs(0, 0);
        caller.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    @Test
    void aHelperThatOpensAFileMovesThePathFindingToTheCallerThatPassesInput() {
        ParsedClass parsed = new ClassFileParser().parse(viaHelpers(), "x/Gen.class", ClassOrigin.APPLICATION, null,
                s -> false, new ParseBudget(100_000, 100_000));
        List<SqlFlow> flows = SqlFlowPass.complete(List.of(parsed)).get(0).sqlFlows();
        assertEquals(1, flows.size());
        assertEquals("caller", flows.get(0).method().name());
        assertEquals(SqlFlow.PATH, flows.get(0).family());
        assertTrue(flows.get(0).viaHelper());
    }

    @Test
    void eachFamilyBecomesItsOwnKindOfFindingAndTheSqlAnalyzerIgnoresTheOthers() {
        List<SqlFlow> path = flows("(" + STRING + ")V", m -> newFile(m, a -> a.visitVarInsn(Opcodes.ALOAD, 0)));
        List<SqlFlow> ssrf = flows("(" + STRING + ")V", m -> {
            m.visitTypeInsn(Opcodes.NEW, "java/net/URL");
            m.visitInsn(Opcodes.DUP);
            m.visitVarInsn(Opcodes.ALOAD, 0);
            m.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/net/URL", "<init>", "(" + STRING + ")V", false);
            m.visitInsn(Opcodes.POP);
        });
        List<SqlFlow> sql = flows("(Ljava/sql/Statement;" + STRING + ")V", m -> {
            m.visitVarInsn(Opcodes.ALOAD, 0);
            m.visitVarInsn(Opcodes.ALOAD, 1);
            m.visitMethodInsn(Opcodes.INVOKEINTERFACE, "java/sql/Statement", "execute", "(" + STRING + ")Z", true);
            m.visitInsn(Opcodes.POP);
        });
        List<SqlFlow> all = new java.util.ArrayList<>(sql);
        all.addAll(path);
        all.addAll(ssrf);
        FindingFactory factory = new FindingFactory("0".repeat(64));
        assertEquals(List.of(Finding.SQL_INJECTION_CANDIDATE, Finding.PATH_TRAVERSAL_CANDIDATE, Finding.SSRF_CANDIDATE),
                new SqlInjectionAnalyzer().analyze(all, factory).stream().map(Finding::kind).toList());
        Finding pathFinding = new SqlInjectionAnalyzer().analyze(path, factory).get(0);
        assertTrue(pathFinding.limitations().stream().anyMatch(l -> l.contains("normalisation")));
        assertEquals("java.io.File#<init>", pathFinding.value().get("sink"));
    }

    /** {@code run(Statement, String)} sends its text to the database; {@code caller} passes it input. */
    private static byte[] sqlViaHelper() {
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS | ClassWriter.COMPUTE_FRAMES);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "x/Sql", null, "java/lang/Object", null);
        MethodVisitor run = writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "run",
                "(Ljava/sql/Statement;" + STRING + ")V", null, new String[] {"java/sql/SQLException"});
        run.visitCode();
        run.visitVarInsn(Opcodes.ALOAD, 0);
        run.visitVarInsn(Opcodes.ALOAD, 1);
        run.visitMethodInsn(Opcodes.INVOKEINTERFACE, "java/sql/Statement", "execute", "(" + STRING + ")Z", true);
        run.visitInsn(Opcodes.POP);
        run.visitInsn(Opcodes.RETURN);
        run.visitMaxs(0, 0);
        run.visitEnd();
        MethodVisitor caller = writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "caller",
                "(Ljava/sql/Statement;Ljava/io/BufferedReader;)V", null, new String[] {"java/lang/Exception"});
        caller.visitCode();
        caller.visitVarInsn(Opcodes.ALOAD, 0);
        caller.visitVarInsn(Opcodes.ALOAD, 1);
        caller.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/io/BufferedReader", "readLine", "()" + STRING, false);
        caller.visitMethodInsn(Opcodes.INVOKESTATIC, "x/Sql", "run", "(Ljava/sql/Statement;" + STRING + ")V", false);
        caller.visitInsn(Opcodes.RETURN);
        caller.visitMaxs(0, 0);
        caller.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    @Test
    void classesThatOnlyOpenFilesDoNotUseUpTheRetentionRoomOfTheSqlClasses() {
        byte[] sql = sqlViaHelper();
        byte[] file = SqlFlowRulesTest.generate("(" + STRING + ")V", m -> newFile(m, a -> a.visitVarInsn(Opcodes.ALOAD, 0)));
        ParseBudget budget = new ParseBudget(100_000, 100_000, sql.length);
        ClassFileParser parser = new ClassFileParser();
        ParsedClass first = parser.parse(file, "x/Gen.class", ClassOrigin.APPLICATION, null, s -> false, budget);
        ParsedClass second = parser.parse(sql, "x/Sql.class", ClassOrigin.APPLICATION, null, s -> false, budget);
        List<SqlFlow> flows = SqlFlowPass.complete(List.of(first, second)).get(1).sqlFlows();
        assertEquals(1, flows.size());
        assertEquals("caller", flows.get(0).method().name());
        assertEquals(SqlFlow.SQL, flows.get(0).family());
        assertTrue(flows.get(0).viaHelper());
    }
}
