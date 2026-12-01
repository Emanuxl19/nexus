package dev.nexus;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.nexus.bytecode.ClassFileParser;
import dev.nexus.bytecode.ParseBudget;
import dev.nexus.domain.ClassOrigin;
import dev.nexus.domain.SecurityObservation;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.Opcodes;

/** Digest helpers of libraries carry the algorithm in their name, so the call alone is the finding. */
class LibraryDigestTest {

    private static final String SPRING = "org/springframework/util/DigestUtils";
    private static final String CODEC = "org/apache/commons/codec/digest/DigestUtils";

    private static List<SecurityObservation> scan(String owner, String method) {
        byte[] bytes = SqlFlowRulesTest.generate("([B)V", m -> {
            m.visitVarInsn(Opcodes.ALOAD, 0);
            m.visitMethodInsn(Opcodes.INVOKESTATIC, owner, method, "([B)Ljava/lang/String;", false);
            m.visitInsn(Opcodes.POP);
        });
        return new ClassFileParser().parse(bytes, "x/Gen.class", ClassOrigin.APPLICATION, null, s -> false,
                new ParseBudget(100_000, 100_000)).observations();
    }

    @Test
    void aBrokenDigestHelperIsReportedWithoutAConstantAlgorithm() {
        for (String method : List.of("md5Digest", "md5DigestAsHex", "appendMd5DigestAsHex")) {
            List<SecurityObservation> found = scan(SPRING, method);
            assertEquals(1, found.size(), method);
            assertEquals("WEAK_CRYPTO", found.get(0).kind());
            assertEquals("org.springframework.util.DigestUtils." + method, found.get(0).detail());
        }
        for (String method : List.of("md2", "md2Hex", "md5", "md5Hex", "sha", "shaHex", "sha1", "sha1Hex",
                "getMd2Digest", "getMd5Digest", "getShaDigest", "getSha1Digest")) {
            assertEquals(1, scan(CODEC, method).size(), method);
        }
        assertEquals(1, scan("org/apache/commons/codec/digest/HmacUtils", "hmacMd5").size());
        assertEquals(1, scan("org/apache/commons/codec/digest/HmacUtils", "hmacMd5Hex").size());
        assertEquals(1, scan("com/google/common/hash/Hashing", "md5").size());
        assertEquals(1, scan("com/google/common/hash/Hashing", "sha1").size());
    }

    @Test
    void aStrongDigestHelperOrAnotherOwnerIsNot() {
        assertEquals(List.of(), scan(CODEC, "sha256Hex"));
        assertEquals(List.of(), scan(CODEC, "sha512"));
        assertEquals(List.of(), scan("org/apache/commons/codec/digest/HmacUtils", "hmacSha256"));
        assertEquals(List.of(), scan("com/google/common/hash/Hashing", "sha256"));
        assertEquals(List.of(), scan("x/Other", "md5Hex"));
    }
}
