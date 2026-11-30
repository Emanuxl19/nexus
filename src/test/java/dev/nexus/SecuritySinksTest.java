package dev.nexus;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.nexus.bytecode.ClassFileParser;
import dev.nexus.bytecode.ParseBudget;
import dev.nexus.domain.ClassOrigin;
import dev.nexus.domain.SecurityObservation;
import java.util.List;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/** Token signing keys and cookies added to a response without the Secure flag. */
class SecuritySinksTest {

    private static final String STRING = "Ljava/lang/String;";
    private static final String BUILDER = "io/jsonwebtoken/JwtBuilder";
    private static final String RESPONSE = "javax/servlet/http/HttpServletResponse";
    private static final String COOKIE = "javax/servlet/http/Cookie";

    private static List<SecurityObservation> scan(String descriptor, Consumer<MethodVisitor> body) {
        return new ClassFileParser().parse(SqlFlowRulesTest.generate(descriptor, body), "x/Gen.class",
                ClassOrigin.APPLICATION, null, s -> false, new ParseBudget(100_000, 100_000)).observations();
    }

    private static void signWith(MethodVisitor m, Consumer<MethodVisitor> key) {
        m.visitVarInsn(Opcodes.ALOAD, 0);
        m.visitFieldInsn(Opcodes.GETSTATIC, "io/jsonwebtoken/SignatureAlgorithm", "HS256",
                "Lio/jsonwebtoken/SignatureAlgorithm;");
        key.accept(m);
        m.visitMethodInsn(Opcodes.INVOKEINTERFACE, BUILDER, "signWith",
                "(Lio/jsonwebtoken/SignatureAlgorithm;" + STRING + ")L" + BUILDER + ";", true);
        m.visitInsn(Opcodes.POP);
    }

    @Test
    void aConstantSigningKeyGivenToJjwtIsReportedAndAParameterIsNot() {
        List<SecurityObservation> found = scan("(L" + BUILDER + ";)V", m -> signWith(m, k -> k.visitLdcInsn("shhh")));
        assertEquals(1, found.size());
        assertEquals("HARDCODED_SECRET", found.get(0).kind());
        assertEquals("io.jsonwebtoken.JwtBuilder.signWith", found.get(0).detail());
        assertEquals(4, found.get(0).constantLength());
        assertEquals(List.of(), scan("(L" + BUILDER + ";" + STRING + ")V",
                m -> signWith(m, k -> k.visitVarInsn(Opcodes.ALOAD, 1))));
    }

    @Test
    void aKeyObjectAndAnAlgorithmConstantAreNotSecrets() {
        assertEquals(List.of(), scan("(L" + BUILDER + ";Ljava/security/Key;)V", m -> {
            m.visitVarInsn(Opcodes.ALOAD, 0);
            m.visitVarInsn(Opcodes.ALOAD, 1);
            m.visitFieldInsn(Opcodes.GETSTATIC, "io/jsonwebtoken/SignatureAlgorithm", "HS256",
                    "Lio/jsonwebtoken/SignatureAlgorithm;");
            m.visitMethodInsn(Opcodes.INVOKEINTERFACE, BUILDER, "signWith",
                    "(Ljava/security/Key;Lio/jsonwebtoken/SignatureAlgorithm;)L" + BUILDER + ";", true);
            m.visitInsn(Opcodes.POP);
        }));
    }

    @Test
    void theOtherTokenLibraryEntryPointsTakeTheirKeyFromTheFirstArgument() {
        assertEquals(1, scan("(Lio/jsonwebtoken/JwtParser;)V", m -> {
            m.visitVarInsn(Opcodes.ALOAD, 0);
            m.visitLdcInsn("shhh");
            m.visitMethodInsn(Opcodes.INVOKEINTERFACE, "io/jsonwebtoken/JwtParser", "setSigningKey",
                    "(" + STRING + ")Lio/jsonwebtoken/JwtParser;", true);
            m.visitInsn(Opcodes.POP);
        }).size());
        assertEquals(1, scan("()V", m -> {
            m.visitLdcInsn("shhh");
            m.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/String", "getBytes", "()[B", false);
            m.visitMethodInsn(Opcodes.INVOKESTATIC, "io/jsonwebtoken/security/Keys", "hmacShaKeyFor",
                    "([B)Ljavax/crypto/SecretKey;", false);
            m.visitInsn(Opcodes.POP);
        }).size());
        assertEquals(1, scan("()V", m -> {
            m.visitLdcInsn("shhh");
            m.visitMethodInsn(Opcodes.INVOKESTATIC, "com/auth0/jwt/algorithms/Algorithm", "HMAC256",
                    "(" + STRING + ")Lcom/auth0/jwt/algorithms/Algorithm;", false);
            m.visitInsn(Opcodes.POP);
        }).size());
    }

    private static void newCookie(MethodVisitor m) {
        newCookie(m, 1);
    }

    private static void newCookie(MethodVisitor m, int slot) {
        m.visitTypeInsn(Opcodes.NEW, COOKIE);
        m.visitInsn(Opcodes.DUP);
        m.visitLdcInsn("a");
        m.visitLdcInsn("b");
        m.visitMethodInsn(Opcodes.INVOKESPECIAL, COOKIE, "<init>", "(" + STRING + STRING + ")V", false);
        m.visitVarInsn(Opcodes.ASTORE, slot);
    }

    private static void addCookie(MethodVisitor m) {
        addCookie(m, 1);
    }

    private static void addCookie(MethodVisitor m, int slot) {
        m.visitVarInsn(Opcodes.ALOAD, 0);
        m.visitVarInsn(Opcodes.ALOAD, slot);
        m.visitMethodInsn(Opcodes.INVOKEINTERFACE, RESPONSE, "addCookie", "(L" + COOKIE + ";)V", true);
    }

    private static void setSecure(MethodVisitor m, boolean flag) {
        m.visitVarInsn(Opcodes.ALOAD, 1);
        m.visitInsn(flag ? Opcodes.ICONST_1 : Opcodes.ICONST_0);
        m.visitMethodInsn(Opcodes.INVOKEVIRTUAL, COOKIE, "setSecure", "(Z)V", false);
    }

    private static final String COOKIE_METHOD = "(L" + RESPONSE + ";)V";

    private static List<SecurityObservation> cookies(Consumer<MethodVisitor> body) {
        return scan(COOKIE_METHOD, m -> {
            newCookie(m);
            body.accept(m);
        });
    }

    @Test
    void aCookieCreatedAndAddedWithoutAnySetSecureInTheMethodIsReportedAtTheAddCookieCall() {
        List<SecurityObservation> found = cookies(SecuritySinksTest::addCookie);
        assertEquals(1, found.size());
        assertEquals("INSECURE_COOKIE", found.get(0).kind());
        assertEquals("HttpServletResponse.addCookie without setSecure in the method", found.get(0).detail());
        assertEquals(8, found.get(0).instructionOrdinal());
    }

    @Test
    void aCookieWhoseSecureFlagIsSetInTheMethodIsNotReportedForAddCookie() {
        assertEquals(List.of(), cookies(m -> {
            setSecure(m, true);
            addCookie(m);
        }));
        assertEquals(List.of(), cookies(m -> {
            addCookie(m);
            setSecure(m, true);
        }));
    }

    @Test
    void anExplicitFalseIsReportedOnceAndNotAgainForTheAddCookieCall() {
        List<SecurityObservation> found = cookies(m -> {
            setSecure(m, false);
            addCookie(m);
        });
        assertEquals(1, found.size());
        assertEquals("javax.servlet.http.Cookie.setSecure(false)", found.get(0).detail());
    }

    @Test
    void everyAddCookieCallInAMethodWithoutSetSecureIsReported() {
        assertEquals(2, cookies(m -> {
            addCookie(m);
            addCookie(m);
        }).size());
    }

    @Test
    void aCookieThatComesFromAParameterOrACallMayHaveBeenConfiguredElsewhere() {
        assertEquals(List.of(), scan("(L" + RESPONSE + ";L" + COOKIE + ";)V", m -> {
            m.visitVarInsn(Opcodes.ALOAD, 0);
            m.visitVarInsn(Opcodes.ALOAD, 1);
            m.visitMethodInsn(Opcodes.INVOKEINTERFACE, RESPONSE, "addCookie", "(L" + COOKIE + ";)V", true);
        }));
        assertEquals(List.of(), scan("(L" + RESPONSE + ";)V", m -> {
            m.visitVarInsn(Opcodes.ALOAD, 0);
            m.visitVarInsn(Opcodes.ALOAD, 0);
            m.visitMethodInsn(Opcodes.INVOKESTATIC, "x/Gen", "make", "(L" + RESPONSE + ";)L" + COOKIE + ";", false);
            m.visitMethodInsn(Opcodes.INVOKEINTERFACE, RESPONSE, "addCookie", "(L" + COOKIE + ";)V", true);
        }));
    }

    @Test
    void aCookieThatMayBeEitherNewOrFromACallIsNotReported() {
        assertEquals(List.of(), scan("(L" + RESPONSE + ";Z)V", m -> {
            org.objectweb.asm.Label other = new org.objectweb.asm.Label();
            org.objectweb.asm.Label join = new org.objectweb.asm.Label();
            m.visitVarInsn(Opcodes.ILOAD, 1);
            m.visitJumpInsn(Opcodes.IFEQ, other);
            newCookie(m, 2);
            m.visitJumpInsn(Opcodes.GOTO, join);
            m.visitLabel(other);
            m.visitVarInsn(Opcodes.ALOAD, 0);
            m.visitMethodInsn(Opcodes.INVOKESTATIC, "x/Gen", "make", "(L" + RESPONSE + ";)L" + COOKIE + ";", false);
            m.visitVarInsn(Opcodes.ASTORE, 2);
            m.visitLabel(join);
            addCookie(m, 2);
        }));
    }

    @Test
    void aCookieCreatedWithAnEmptyValueCarriesNothingAndIsNotReported() {
        assertEquals(List.of(), scan(COOKIE_METHOD, m -> {
            m.visitTypeInsn(Opcodes.NEW, COOKIE);
            m.visitInsn(Opcodes.DUP);
            m.visitLdcInsn("a");
            m.visitLdcInsn("");
            m.visitMethodInsn(Opcodes.INVOKESPECIAL, COOKIE, "<init>", "(" + STRING + STRING + ")V", false);
            m.visitVarInsn(Opcodes.ASTORE, 1);
            addCookie(m);
        }));
    }

    @Test
    void aCookieWhoseValueIsNotConstantIsReported() {
        assertEquals(1, scan("(L" + RESPONSE + ";" + STRING + ")V", m -> {
            m.visitTypeInsn(Opcodes.NEW, COOKIE);
            m.visitInsn(Opcodes.DUP);
            m.visitLdcInsn("a");
            m.visitVarInsn(Opcodes.ALOAD, 1);
            m.visitMethodInsn(Opcodes.INVOKESPECIAL, COOKIE, "<init>", "(" + STRING + STRING + ")V", false);
            m.visitVarInsn(Opcodes.ASTORE, 2);
            addCookie(m, 2);
        }).size());
    }
}
