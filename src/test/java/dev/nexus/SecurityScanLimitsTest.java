package dev.nexus;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.nexus.bytecode.ClassFileParser;
import dev.nexus.bytecode.ParseBudget;
import dev.nexus.bytecode.ParsedClass;
import dev.nexus.domain.AnalysisResult;
import dev.nexus.domain.ClassOrigin;
import dev.nexus.domain.EvidenceStatus;
import dev.nexus.domain.Finding;
import dev.nexus.testing.Fixtures;
import dev.nexus.testing.JarBuilder;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/** Hostile bytecode is bounded and counted, and the report names what the scan could not read. */
class SecurityScanLimitsTest {

    private static final String STRING = "Ljava/lang/String;";
    private static final String GET_INSTANCE = "(" + STRING + ")Ljavax/crypto/Cipher;";

    @TempDir
    Path temp;

    private static ParsedClass parse(String descriptor, Consumer<MethodVisitor> body) {
        return new ClassFileParser().parse(SqlFlowRulesTest.generate(descriptor, body), "x/Gen.class",
                ClassOrigin.APPLICATION, null, s -> false, new ParseBudget(100_000, 100_000));
    }

    private static void cipher(MethodVisitor m, String transformation) {
        m.visitLdcInsn(transformation);
        m.visitMethodInsn(Opcodes.INVOKESTATIC, "javax/crypto/Cipher", "getInstance", GET_INSTANCE, false);
        m.visitInsn(Opcodes.POP);
    }

    @Test
    void asymmetricCiphersAreNotWeakBecauseOfTheirEcbLabel() {
        for (String transformation : List.of("RSA/ECB/OAEPWithSHA-256AndMGF1Padding", "RSA/ECB/PKCS1Padding", "RSA")) {
            assertEquals(List.of(), parse("()V", m -> cipher(m, transformation)).observations());
        }
    }

    @Test
    void theAlgorithmTextInAFindingIsShortened() {
        ParsedClass parsed = parse("()V", m -> cipher(m, "DES/" + "x".repeat(5_000)));
        assertEquals(1, parsed.observations().size());
        assertTrue(parsed.observations().get(0).detail().length() < 200);
        assertTrue(parsed.observations().get(0).detail().endsWith("..."));
    }

    /** Six variables, each assigned from the previous one in {@code branches} different cases. */
    private static void explosion(MethodVisitor m, int branches) {
        for (int level = 1; level <= 6; level++) {
            int previous = level == 1 ? 0 : level;
            int current = level + 1;
            Label end = new Label();
            Label fallback = new Label();
            Label[] cases = new Label[branches];
            for (int i = 0; i < branches; i++) {
                cases[i] = new Label();
            }
            m.visitVarInsn(Opcodes.ILOAD, 1);
            m.visitTableSwitchInsn(0, branches - 1, fallback, cases);
            for (Label label : cases) {
                m.visitLabel(label);
                m.visitVarInsn(Opcodes.ALOAD, previous);
                m.visitVarInsn(Opcodes.ASTORE, current);
                m.visitJumpInsn(Opcodes.GOTO, end);
            }
            m.visitLabel(fallback);
            m.visitVarInsn(Opcodes.ALOAD, previous);
            m.visitVarInsn(Opcodes.ASTORE, current);
            m.visitLabel(end);
        }
        m.visitVarInsn(Opcodes.ALOAD, 7);
        m.visitMethodInsn(Opcodes.INVOKESTATIC, "javax/crypto/Cipher", "getInstance", GET_INSTANCE, false);
        m.visitInsn(Opcodes.POP);
    }

    @Test
    void aMethodThatNeedsTooMuchWorkIsSkippedAndCounted() {
        ParsedClass parsed = parse("(" + STRING + "I)V", m -> explosion(m, 60));
        assertEquals(List.of(), parsed.observations());
        assertEquals(1, parsed.flowMethodsSkipped());
    }

    @Test
    void aMethodWithHugeFramesIsSkippedAndCountedWithoutAllocatingThem() {
        ParsedClass parsed = parse("()V", m -> {
            m.visitInsn(Opcodes.ICONST_0);
            m.visitVarInsn(Opcodes.ISTORE, 60_000);
            for (int i = 0; i < 300; i++) {
                m.visitInsn(Opcodes.NOP);
            }
            cipher(m, "DES");
        });
        assertEquals(List.of(), parsed.observations());
        assertEquals(1, parsed.flowMethodsSkipped());
    }

    @Test
    void aMethodWithoutAnyTargetCallIsNeverCountedEvenWhenItIsHuge() {
        ParsedClass parsed = parse("()V", m -> {
            m.visitInsn(Opcodes.ICONST_0);
            m.visitVarInsn(Opcodes.ISTORE, 60_000);
            for (int i = 0; i < 300; i++) {
                m.visitInsn(Opcodes.NOP);
            }
        });
        assertEquals(0, parsed.flowMethodsSkipped());
    }

    private static void newRandom(MethodVisitor m, int times) {
        for (int i = 0; i < times; i++) {
            m.visitTypeInsn(Opcodes.NEW, "java/util/Random");
            m.visitInsn(Opcodes.DUP);
            m.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/util/Random", "<init>", "()V", false);
            m.visitInsn(Opcodes.POP);
        }
    }

    @Test
    void atMostAThousandObservationsAreKeptPerClassAndTheRestIsCounted() {
        ParsedClass exact = parse("()V", m -> newRandom(m, 1_000));
        assertEquals(1_000, exact.observations().size());
        assertEquals(0, exact.flowMethodsSkipped());
        ParsedClass over = parse("()V", m -> newRandom(m, 1_003));
        assertEquals(1_000, over.observations().size());
        assertEquals(3, over.flowMethodsSkipped());
    }

    @Test
    void theAlgorithmTextIsCutOnlyBeyondSixtyFourCharacters() {
        String kept = parse("()V", m -> cipher(m, "DES/" + "x".repeat(60))).observations().get(0).detail();
        String cut = parse("()V", m -> cipher(m, "DES/" + "x".repeat(61))).observations().get(0).detail();
        assertTrue(kept.endsWith("x"));
        assertTrue(cut.endsWith("xxx..."));
    }

    @Test
    void copiesAreFollowedAcrossSeveralLocals() {
        ParsedClass parsed = parse("()V", m -> {
            m.visitLdcInsn("DES");
            m.visitVarInsn(Opcodes.ASTORE, 0);
            for (int i = 0; i < 8; i++) {
                m.visitVarInsn(Opcodes.ALOAD, i);
                m.visitVarInsn(Opcodes.ASTORE, i + 1);
            }
            m.visitVarInsn(Opcodes.ALOAD, 8);
            m.visitMethodInsn(Opcodes.INVOKESTATIC, "javax/crypto/Cipher", "getInstance", GET_INSTANCE, false);
            m.visitInsn(Opcodes.POP);
        });
        assertEquals(1, parsed.observations().size());
    }

    @Test
    void aSecretKeySpecWithOffsetAndLengthTakesTheKeyFromTheFirstArgument() {
        ParsedClass parsed = parse("()V", m -> {
            m.visitTypeInsn(Opcodes.NEW, "javax/crypto/spec/SecretKeySpec");
            m.visitInsn(Opcodes.DUP);
            m.visitLdcInsn("0123456789abcdef");
            m.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/String", "getBytes", "()[B", false);
            m.visitInsn(Opcodes.ICONST_0);
            m.visitIntInsn(Opcodes.BIPUSH, 16);
            m.visitLdcInsn("AES");
            m.visitMethodInsn(Opcodes.INVOKESPECIAL, "javax/crypto/spec/SecretKeySpec", "<init>",
                    "([BII" + STRING + ")V", false);
            m.visitInsn(Opcodes.POP);
        });
        assertEquals(1, parsed.observations().size());
        assertEquals(16, parsed.observations().get(0).constantLength());
    }

    @Test
    void anInsecureCookieReachesTheReportAsAnInferredFinding() throws Exception {
        byte[] bytes = SqlFlowRulesTest.generate("(Ljavax/servlet/http/Cookie;)V", m -> {
            m.visitVarInsn(Opcodes.ALOAD, 0);
            m.visitInsn(Opcodes.ICONST_0);
            m.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "javax/servlet/http/Cookie", "setSecure", "(Z)V", false);
        });
        AnalysisResult result = Fixtures.analyze(Fixtures.write(temp, "cookie.jar",
                new JarBuilder().manifest().add("x/Gen.class", bytes).build()));
        List<Finding> found = result.findings().stream()
                .filter(f -> f.kind().equals(Finding.INSECURE_COOKIE_CANDIDATE)).toList();
        assertEquals(1, found.size());
        assertEquals(EvidenceStatus.INFERRED, found.get(0).status());
        assertEquals("javax.servlet.http.Cookie.setSecure(false)", found.get(0).value().get("api"));
    }
}
