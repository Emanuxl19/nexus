package dev.nexus;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.nexus.bytecode.ClassFileParser;
import dev.nexus.bytecode.ParseBudget;
import dev.nexus.bytecode.ParsedClass;
import dev.nexus.bytecode.SqlFlowPass;
import dev.nexus.domain.ClassOrigin;
import dev.nexus.domain.SqlFlow;
import dev.nexus.testing.Fixtures;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/** Strings that come from split input and from uploaded files are untrusted, like request parameters. */
class SqlFlowInputApiTest {

    private static List<SqlFlow> flows(byte[] bytes, String name) {
        ParsedClass parsed = new ClassFileParser().parse(bytes, name + ".class", ClassOrigin.APPLICATION, null,
                s -> false, new ParseBudget(100_000, 100_000));
        return SqlFlowPass.complete(List.of(parsed)).get(0).sqlFlows();
    }

    /** A static method that passes the text returned by {@code owner.method()} on a receiver to a statement. */
    private static List<SqlFlow> flowsFromCall(String owner, String method, boolean ownerIsInterface) {
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "x/Gen", null, "java/lang/Object", null);
        MethodVisitor m = writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "m",
                "(Ljava/sql/Statement;L" + owner + ";)V", null, null);
        m.visitCode();
        m.visitVarInsn(Opcodes.ALOAD, 0);
        m.visitVarInsn(Opcodes.ALOAD, 1);
        boolean withArgument = method.equals("getHeader");
        if (withArgument) {
            m.visitLdcInsn("h");
        }
        m.visitMethodInsn(ownerIsInterface ? Opcodes.INVOKEINTERFACE : Opcodes.INVOKEVIRTUAL, owner, method,
                withArgument ? "(Ljava/lang/String;)Ljava/lang/String;" : "()Ljava/lang/String;", ownerIsInterface);
        m.visitMethodInsn(Opcodes.INVOKEINTERFACE, "java/sql/Statement", "execute", "(Ljava/lang/String;)Z", true);
        m.visitInsn(Opcodes.POP);
        m.visitInsn(Opcodes.RETURN);
        m.visitMaxs(0, 0);
        m.visitEnd();
        writer.visitEnd();
        return flows(writer.toByteArray(), "x/Gen");
    }

    @Test
    void piecesOfASplitInputKeepTheInputAsTheirSource() {
        List<SqlFlow> flows = flows(Fixtures.classBytes("fixtures/sqlflow/SplitValues"),
                "fixtures/sqlflow/SplitValues");
        assertEquals(List.of("splitsInput", "splitsInputWithALimit"),
                flows.stream().map(f -> f.method().name()).sorted().toList());
        assertEquals("INPUT_API", flows.get(0).sources().get(0).kind());
    }

    @Test
    void theRegexOfASplitIsNotReportedAsAFragmentOfTheQuery() {
        List<SqlFlow> flows = flows(Fixtures.classBytes("fixtures/sqlflow/SplitValues"),
                "fixtures/sqlflow/SplitValues");
        for (SqlFlow flow : flows) {
            assertEquals(false, flow.fragments().contains(";"));
        }
    }

    @Test
    void uploadedFileNamesAndPartsAreInputs() {
        String[][] apis = {{"org/apache/commons/fileupload/FileItem", "getName"},
            {"org/apache/commons/fileupload/FileItem", "getString"},
            {"org/apache/commons/fileupload/FileItem", "getFieldName"},
            {"org/apache/commons/fileupload/FileItemStream", "getName"},
            {"org/apache/commons/fileupload/FileItemStream", "getFieldName"},
            {"org/springframework/web/multipart/MultipartFile", "getOriginalFilename"},
            {"org/springframework/web/multipart/MultipartFile", "getName"},
            {"jakarta/servlet/http/Part", "getSubmittedFileName"}, {"jakarta/servlet/http/Part", "getHeader"},
            {"javax/servlet/http/Part", "getSubmittedFileName"}, {"javax/servlet/http/Part", "getHeader"}};
        for (String[] api : apis) {
            List<SqlFlow> flows = flowsFromCall(api[0], api[1], true);
            assertEquals(1, flows.size(), api[0] + "." + api[1]);
            assertEquals("INPUT_API", flows.get(0).sources().get(0).kind());
        }
    }

    @Test
    void aFileNameOfALocalFileIsNotAnInput() {
        assertEquals(0, flowsFromCall("java/io/File", "getName", false).size());
    }

    /** {@code m(Statement st, BufferedReader reader)} executes the text that {@code text} leaves on the stack. */
    private static List<SqlFlow> flowsFromText(java.util.function.Consumer<MethodVisitor> text) {
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS | ClassWriter.COMPUTE_FRAMES);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "x/Gen", null, "java/lang/Object", null);
        MethodVisitor m = writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "m",
                "(Ljava/sql/Statement;Ljava/io/BufferedReader;)V", null,
                new String[] {"java/io/IOException", "java/sql/SQLException"});
        m.visitCode();
        m.visitVarInsn(Opcodes.ALOAD, 0);
        text.accept(m);
        m.visitMethodInsn(Opcodes.INVOKEINTERFACE, "java/sql/Statement", "execute", "(Ljava/lang/String;)Z", true);
        m.visitInsn(Opcodes.POP);
        m.visitInsn(Opcodes.RETURN);
        m.visitMaxs(0, 0);
        m.visitEnd();
        writer.visitEnd();
        return flows(writer.toByteArray(), "x/Gen");
    }

    private static void readLine(MethodVisitor m) {
        m.visitVarInsn(Opcodes.ALOAD, 1);
        m.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/io/BufferedReader", "readLine", "()Ljava/lang/String;", false);
    }

    /** Pushes {@code new String(<bytes>, "UTF-8")}, where {@code bytes} pushes the byte array. */
    private static java.util.function.Consumer<MethodVisitor> newString(
            java.util.function.Consumer<MethodVisitor> bytes) {
        return m -> {
            m.visitTypeInsn(Opcodes.NEW, "java/lang/String");
            m.visitInsn(Opcodes.DUP);
            bytes.accept(m);
            m.visitLdcInsn("UTF-8");
            m.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/String", "<init>", "([BLjava/lang/String;)V", false);
        };
    }

    @Test
    void textDecodedFromBase64BytesKeepsTheInput() {
        List<SqlFlow> commons = flowsFromText(newString(m -> {
            readLine(m);
            m.visitMethodInsn(Opcodes.INVOKESTATIC, "org/apache/commons/codec/binary/Base64", "decodeBase64",
                    "(Ljava/lang/String;)[B", false);
        }));
        assertEquals(1, commons.size());
        assertEquals("INPUT_API", commons.get(0).sources().get(0).kind());
        List<SqlFlow> jdk = flowsFromText(newString(m -> {
            m.visitMethodInsn(Opcodes.INVOKESTATIC, "java/util/Base64", "getDecoder", "()Ljava/util/Base64$Decoder;",
                    false);
            readLine(m);
            m.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/util/Base64$Decoder", "decode", "(Ljava/lang/String;)[B",
                    false);
        }));
        assertEquals(1, jdk.size());
        assertEquals(List.of(), flowsFromText(newString(m -> {
            m.visitInsn(Opcodes.ICONST_0);
            m.visitIntInsn(Opcodes.NEWARRAY, Opcodes.T_BYTE);
        })));
    }

    @Test
    void textBuiltFromTheBytesOfAnInputStringKeepsTheInputButTheCharsetIsNotAFragment() {
        List<SqlFlow> flows = flowsFromText(newString(m -> {
            readLine(m);
            m.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/String", "getBytes", "()[B", false);
        }));
        assertEquals(1, flows.size());
        assertEquals(false, flows.get(0).fragments().contains("UTF-8"));
    }

    @Test
    void aMapStyleGetOnAnyOwnerCarriesTheReceiverOrigin() {
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS | ClassWriter.COMPUTE_FRAMES);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "x/Gen", null, "java/lang/Object", null);
        MethodVisitor m = writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "m",
                "(Ljava/sql/Statement;Lx/Headers;)V", null, new String[] {"java/sql/SQLException"});
        m.visitCode();
        m.visitVarInsn(Opcodes.ALOAD, 0);
        m.visitVarInsn(Opcodes.ALOAD, 1);
        m.visitLdcInsn("kid");
        m.visitMethodInsn(Opcodes.INVOKEINTERFACE, "x/Headers", "get", "(Ljava/lang/Object;)Ljava/lang/Object;", true);
        m.visitTypeInsn(Opcodes.CHECKCAST, "java/lang/String");
        m.visitMethodInsn(Opcodes.INVOKEINTERFACE, "java/sql/Statement", "execute", "(Ljava/lang/String;)Z", true);
        m.visitInsn(Opcodes.POP);
        m.visitInsn(Opcodes.RETURN);
        m.visitMaxs(0, 0);
        m.visitEnd();
        writer.visitEnd();
        List<SqlFlow> flows = flows(writer.toByteArray(), "x/Gen");
        assertEquals(1, flows.size());
        assertEquals("PARAMETER", flows.get(0).sources().get(0).kind());
    }

    @Test
    void aStaticGetIsNotAContainerReadAndDoesNotReadAnUnrelatedStackValue() {
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS | ClassWriter.COMPUTE_FRAMES);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "x/Gen", null, "java/lang/Object", null);
        writer.visitField(Opcodes.ACC_STATIC, "st", "Ljava/sql/Statement;", null, null).visitEnd();
        MethodVisitor under = writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "underneath",
                "(Ljava/sql/Statement;)V", null, new String[] {"java/sql/SQLException"});
        under.visitCode();
        under.visitVarInsn(Opcodes.ALOAD, 0);
        under.visitLdcInsn("sql");
        under.visitMethodInsn(Opcodes.INVOKESTATIC, "x/Config", "get", "(Ljava/lang/Object;)Ljava/lang/Object;",
                false);
        under.visitTypeInsn(Opcodes.CHECKCAST, "java/lang/String");
        under.visitMethodInsn(Opcodes.INVOKEINTERFACE, "java/sql/Statement", "execute", "(Ljava/lang/String;)Z",
                true);
        under.visitInsn(Opcodes.POP);
        under.visitInsn(Opcodes.RETURN);
        under.visitMaxs(0, 0);
        under.visitEnd();
        MethodVisitor alone = writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "alone", "()V", null,
                new String[] {"java/sql/SQLException"});
        alone.visitCode();
        alone.visitLdcInsn("k");
        alone.visitMethodInsn(Opcodes.INVOKESTATIC, "x/Config", "get", "(Ljava/lang/Object;)Ljava/lang/Object;",
                false);
        alone.visitTypeInsn(Opcodes.CHECKCAST, "java/lang/String");
        alone.visitVarInsn(Opcodes.ASTORE, 0);
        alone.visitFieldInsn(Opcodes.GETSTATIC, "x/Gen", "st", "Ljava/sql/Statement;");
        alone.visitVarInsn(Opcodes.ALOAD, 0);
        alone.visitMethodInsn(Opcodes.INVOKEINTERFACE, "java/sql/Statement", "execute", "(Ljava/lang/String;)Z", true);
        alone.visitInsn(Opcodes.POP);
        alone.visitInsn(Opcodes.RETURN);
        alone.visitMaxs(0, 0);
        alone.visitEnd();
        writer.visitEnd();
        ParsedClass parsed = new ClassFileParser().parse(writer.toByteArray(), "x/Gen.class", ClassOrigin.APPLICATION,
                null, s -> false, new ParseBudget(100_000, 100_000));
        ParsedClass done = SqlFlowPass.complete(List.of(parsed)).get(0);
        assertEquals(List.of(), done.sqlFlows());
        assertEquals(0, done.flowMethodsSkipped());
    }

    @Test
    void onlyTheTextBuiltFromTheInputIsReportedWhenAnotherStringIsBuiltFromConstants() {
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS | ClassWriter.COMPUTE_FRAMES);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "x/Gen", null, "java/lang/Object", null);
        MethodVisitor m = writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "m",
                "(Ljava/sql/Statement;Ljava/io/BufferedReader;)V", null,
                new String[] {"java/io/IOException", "java/sql/SQLException"});
        m.visitCode();
        for (int pass = 0; pass < 2; pass++) {
            m.visitVarInsn(Opcodes.ALOAD, 0);
            m.visitTypeInsn(Opcodes.NEW, "java/lang/String");
            m.visitInsn(Opcodes.DUP);
            if (pass == 0) {
                m.visitInsn(Opcodes.ICONST_0);
                m.visitIntInsn(Opcodes.NEWARRAY, Opcodes.T_BYTE);
            } else {
                m.visitVarInsn(Opcodes.ALOAD, 1);
                m.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/io/BufferedReader", "readLine",
                        "()Ljava/lang/String;", false);
                m.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/String", "toCharArray", "()[C", false);
            }
            m.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/String", "<init>", pass == 0 ? "([B)V" : "([C)V",
                    false);
            m.visitMethodInsn(Opcodes.INVOKEINTERFACE, "java/sql/Statement", "execute", "(Ljava/lang/String;)Z", true);
            m.visitInsn(Opcodes.POP);
        }
        m.visitInsn(Opcodes.RETURN);
        m.visitMaxs(0, 0);
        m.visitEnd();
        writer.visitEnd();
        List<SqlFlow> flows = flows(writer.toByteArray(), "x/Gen");
        assertEquals(1, flows.size());
        assertEquals("INPUT_API", flows.get(0).sources().get(0).kind());
    }
}
