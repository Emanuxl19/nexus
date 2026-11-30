package dev.nexus;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.nexus.bytecode.ClassFileParser;
import dev.nexus.bytecode.ParseBudget;
import dev.nexus.bytecode.ParsedClass;
import dev.nexus.bytecode.SqlFlowPass;
import dev.nexus.domain.ClassOrigin;
import dev.nexus.domain.SqlFlow;
import java.util.List;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/** Header names are input, and base64 encoders carry the value of their argument like the decoders do. */
class SqlFlowEncodersTest {

    private static final String STRING = "Ljava/lang/String;";

    private static List<SqlFlow> flows(String descriptor, Consumer<MethodVisitor> body) {
        byte[] bytes = SqlFlowRulesTest.generate(descriptor, body);
        ParsedClass parsed = new ClassFileParser().parse(bytes, "x/Gen.class", ClassOrigin.APPLICATION, null,
                s -> false, new ParseBudget(100_000, 100_000));
        return SqlFlowPass.complete(List.of(parsed)).get(0).sqlFlows();
    }

    private static void execute(MethodVisitor m) {
        m.visitMethodInsn(Opcodes.INVOKEINTERFACE, "java/sql/Statement", "execute", "(" + STRING + ")Z", true);
        m.visitInsn(Opcodes.POP);
    }

    private static List<SqlFlow> headerName(String request) {
        return flows("(Ljava/sql/Statement;L" + request + ";)V", m -> {
            m.visitVarInsn(Opcodes.ALOAD, 0);
            m.visitVarInsn(Opcodes.ALOAD, 1);
            m.visitMethodInsn(Opcodes.INVOKEINTERFACE, request, "getHeaderNames", "()Ljava/util/Enumeration;", true);
            m.visitMethodInsn(Opcodes.INVOKEINTERFACE, "java/util/Enumeration", "nextElement",
                    "()Ljava/lang/Object;", true);
            m.visitTypeInsn(Opcodes.CHECKCAST, "java/lang/String");
            execute(m);
        });
    }

    @Test
    void aHeaderNameIsAnInputOfTheRequest() {
        for (String request : List.of("javax/servlet/http/HttpServletRequest",
                "jakarta/servlet/http/HttpServletRequest")) {
            List<SqlFlow> flows = headerName(request);
            assertEquals(1, flows.size(), request);
            assertEquals("INPUT_API", flows.get(0).sources().get(0).kind());
            assertEquals(request.replace('/', '.') + ".getHeaderNames", flows.get(0).sources().get(0).detail());
        }
    }

    @Test
    void theNamesOfAnotherTypeAreNotInput() {
        assertEquals(List.of(), flows("(Ljava/sql/Statement;Ljava/util/Properties;)V", m -> {
            m.visitVarInsn(Opcodes.ALOAD, 0);
            m.visitVarInsn(Opcodes.ALOAD, 1);
            m.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/util/Properties", "getHeaderNames",
                    "()Ljava/util/Enumeration;", false);
            m.visitMethodInsn(Opcodes.INVOKEINTERFACE, "java/util/Enumeration", "nextElement",
                    "()Ljava/lang/Object;", true);
            m.visitTypeInsn(Opcodes.CHECKCAST, "java/lang/String");
            execute(m);
        }));
    }

    /** {@code execute(new String(Base64.encodeBase64(p.getBytes())))} with the parameter or a constant as {@code p}. */
    private static List<SqlFlow> commonsEncoded(String method, boolean constant) {
        return flows("(Ljava/sql/Statement;" + STRING + ")V", m -> {
            m.visitVarInsn(Opcodes.ALOAD, 0);
            m.visitTypeInsn(Opcodes.NEW, "java/lang/String");
            m.visitInsn(Opcodes.DUP);
            if (constant) {
                m.visitLdcInsn("fixed");
            } else {
                m.visitVarInsn(Opcodes.ALOAD, 1);
            }
            m.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/String", "getBytes", "()[B", false);
            m.visitMethodInsn(Opcodes.INVOKESTATIC, "org/apache/commons/codec/binary/Base64", method, "([B)[B", false);
            m.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/String", "<init>", "([B)V", false);
            execute(m);
        });
    }

    @Test
    void theCommonsCodecEncodersCarryTheValueOfTheirArgument() {
        for (String method : List.of("encodeBase64", "encodeBase64URLSafe")) {
            assertEquals(1, commonsEncoded(method, false).size(), method);
            assertEquals(List.of(), commonsEncoded(method, true), method);
        }
    }

    @Test
    void theStringEncodersOfCommonsCodecCarryTheValueToo() {
        for (String method : List.of("encodeBase64String", "encodeBase64URLSafeString")) {
            assertEquals(1, flows("(Ljava/sql/Statement;" + STRING + ")V", m -> {
                m.visitVarInsn(Opcodes.ALOAD, 0);
                m.visitVarInsn(Opcodes.ALOAD, 1);
                m.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/String", "getBytes", "()[B", false);
                m.visitMethodInsn(Opcodes.INVOKESTATIC, "org/apache/commons/codec/binary/Base64", method,
                        "([B)" + STRING, false);
                execute(m);
            }).size(), method);
        }
    }

    @Test
    void theJdkEncoderCarriesTheValueOfItsArgument() {
        for (boolean constant : List.of(false, true)) {
            List<SqlFlow> flows = flows("(Ljava/sql/Statement;" + STRING + ")V", m -> {
                m.visitVarInsn(Opcodes.ALOAD, 0);
                m.visitMethodInsn(Opcodes.INVOKESTATIC, "java/util/Base64", "getEncoder",
                        "()Ljava/util/Base64$Encoder;", false);
                if (constant) {
                    m.visitLdcInsn("fixed");
                } else {
                    m.visitVarInsn(Opcodes.ALOAD, 1);
                }
                m.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/String", "getBytes", "()[B", false);
                m.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/util/Base64$Encoder", "encodeToString",
                        "([B)" + STRING, false);
                execute(m);
            });
            assertEquals(constant ? 0 : 1, flows.size());
        }
    }
}
