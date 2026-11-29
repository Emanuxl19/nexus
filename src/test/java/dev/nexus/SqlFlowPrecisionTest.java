package dev.nexus;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.nexus.bytecode.ClassFileParser;
import dev.nexus.bytecode.ParseBudget;
import dev.nexus.bytecode.ParsedClass;
import dev.nexus.bytecode.SqlFlowPass;
import dev.nexus.domain.ClassOrigin;
import dev.nexus.domain.SqlFlow;
import dev.nexus.testing.Fixtures;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/** Exact values and exact limits of the SQL data-flow analysis, so that small changes to either are noticed. */
class SqlFlowPrecisionTest {

    private static final String SIGNATURE = "(Ljava/sql/Statement;Ljava/lang/String;)V";

    private static ParsedClass parse(byte[] bytes) {
        return new ClassFileParser().parse(bytes, "x/Gen.class", ClassOrigin.APPLICATION, null, s -> false,
                new ParseBudget(1_000_000, 1_000_000));
    }

    private static ParsedClass complete(byte[] bytes) {
        return SqlFlowPass.complete(List.of(parse(bytes))).get(0);
    }

    private static ParsedClass fixture(String name) {
        return complete(Fixtures.classBytes(name));
    }

    private static SqlFlow flow(ParsedClass parsed, String method) {
        return parsed.sqlFlows().stream().filter(f -> f.method().name().equals(method)).findFirst().orElseThrow();
    }

    private static void execute(MethodVisitor m) {
        m.visitMethodInsn(Opcodes.INVOKEINTERFACE, "java/sql/Statement", "execute", "(Ljava/lang/String;)Z", true);
        m.visitInsn(Opcodes.POP);
    }

    /** One static method m(Statement, String); the body is written by the caller and RETURN is appended. */
    private static byte[] generated(int flags, int maxStack, int maxLocals, Consumer<MethodVisitor> body) {
        ClassWriter writer = new ClassWriter(flags);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "x/Gen", null, "java/lang/Object", null);
        MethodVisitor m = writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "m", SIGNATURE, null, null);
        m.visitCode();
        body.accept(m);
        m.visitInsn(Opcodes.RETURN);
        m.visitMaxs(maxStack, maxLocals);
        m.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static byte[] generated(Consumer<MethodVisitor> body) {
        return generated(ClassWriter.COMPUTE_MAXS, 0, 0, body);
    }

    private static Consumer<MethodVisitor> sinkThenNops(int nops) {
        return m -> {
            m.visitVarInsn(Opcodes.ALOAD, 0);
            m.visitVarInsn(Opcodes.ALOAD, 1);
            execute(m);
            for (int i = 0; i < nops; i++) {
                m.visitInsn(Opcodes.NOP);
            }
        };
    }

    @Test
    void fragmentsAreTheConstantPiecesInOrder() {
        ParsedClass repository = fixture("fixtures/sqlflow/QueryRepository");
        assertEquals(List.of("SELECT id FROM users WHERE name = '", "'"), flow(repository, "concatenated").fragments());
        assertEquals(List.of("SELECT id FROM users ORDER BY ", " DESC"), flow(repository, "viaBuilder").fragments());
    }

    @Test
    void fragmentsAreCappedInNumberAndInLength() {
        ParsedClass variants = fixture("fixtures/sqlflow/QueryVariants");
        assertEquals(3, flow(variants, "manyFragments").fragments().size());
        assertEquals(240, flow(variants, "longFragment").fragments().get(0).length());
    }

    @Test
    void concatenationIsToldFromAPlainPassThrough() {
        ParsedClass variants = fixture("fixtures/sqlflow/QueryVariants");
        assertEquals(SqlFlow.CONCATENATION, flow(variants, "viaConcatOnly").construction());
        assertEquals(SqlFlow.DIRECT, flow(variants, "viaTrimOnly").construction());
    }

    @Test
    void theSourceLineIsTheLineOfTheDatabaseCall() throws IOException {
        List<String> lines = Files.readAllLines(Path.of("src/test/java/fixtures/sqlflow/QueryRepository.java"),
                StandardCharsets.UTF_8);
        int expected = 0;
        for (int i = 0; i < lines.size(); i++) {
            if (lines.get(i).contains("executeQuery(\"SELECT id FROM users WHERE name")) {
                expected = i + 1;
            }
        }
        assertTrue(expected > 0);
        assertEquals(expected, flow(fixture("fixtures/sqlflow/QueryRepository"), "concatenated").sourceLine());
    }

    @Test
    void withoutDebugInformationThereIsNoSourceLine() {
        byte[] stripped = Fixtures.withoutDebugInfo(Fixtures.classBytes("fixtures/sqlflow/QueryRepository"));
        assertNull(flow(complete(stripped), "concatenated").sourceLine());
    }

    @Test
    void theInstructionOrdinalCountsEveryRealInstructionIncludingNop() {
        ParsedClass parsed = complete(generated(m -> {
            for (int i = 0; i < 5; i++) {
                m.visitInsn(Opcodes.NOP);
            }
            m.visitVarInsn(Opcodes.ALOAD, 0);
            m.visitVarInsn(Opcodes.ALOAD, 1);
            execute(m);
        }));
        int ordinal = parsed.callSites().stream().filter(c -> c.name().equals("execute")).findFirst().orElseThrow()
                .instructionOrdinal();
        assertEquals(ordinal, parsed.sqlFlows().get(0).instructionOrdinal());
    }

    @Test
    void aMethodOfExactlyTheInstructionLimitIsAnalysedAndOneMoreIsSkipped() {
        ParsedClass atLimit = complete(generated(sinkThenNops(20_000 - 5)));
        assertEquals(1, atLimit.sqlFlows().size());
        assertEquals(0, atLimit.flowMethodsSkipped());
        ParsedClass over = complete(generated(sinkThenNops(20_000 - 4)));
        assertTrue(over.sqlFlows().isEmpty());
        assertEquals(1, over.flowMethodsSkipped());
    }

    @Test
    void theFrameBudgetIsInstructionsTimesLocalsPlusStack() {
        ParsedClass exact = complete(generated(0, 2, 49_998, sinkThenNops(200 - 5)));
        assertEquals(1, exact.sqlFlows().size());
        assertEquals(0, exact.flowMethodsSkipped());
        ParsedClass over = complete(generated(0, 10_000, 45_000, sinkThenNops(200 - 5)));
        assertTrue(over.sqlFlows().isEmpty());
        assertEquals(1, over.flowMethodsSkipped());
    }

    @Test
    void exactlyOneCallBeyondTheClassCapIsCountedAsSkipped() {
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "x/Gen", null, "java/lang/Object", null);
        for (int method = 0; method < 3; method++) {
            MethodVisitor m = writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "m" + method, SIGNATURE, null,
                    null);
            m.visitCode();
            for (int i = 0; i < 6_667; i++) {
                m.visitVarInsn(Opcodes.ALOAD, 1);
                m.visitMethodInsn(Opcodes.INVOKESTATIC, "x/Other", "f", "(Ljava/lang/String;)V", false);
            }
            m.visitInsn(Opcodes.RETURN);
            m.visitMaxs(0, 0);
            m.visitEnd();
        }
        writer.visitEnd();
        assertEquals(1, complete(writer.toByteArray()).flowMethodsSkipped());
    }

    @Test
    void theDepthLimitFallsBetweenThirtyNineAndFortyConcatenations() {
        assertEquals(1, concatChain(39).sqlFlows().size());
        assertEquals(0, concatChain(39).flowMethodsSkipped());
        assertEquals(1, concatChain(40).flowMethodsSkipped());
    }

    @Test
    void theDepthLimitFallsBetweenThirtyEightAndThirtyNineBuilderAppends() {
        assertEquals(1, builderChain(38).sqlFlows().size());
        assertEquals(0, builderChain(38).flowMethodsSkipped());
        assertEquals(1, builderChain(39).flowMethodsSkipped());
    }

    private static ParsedClass concatChain(int count) {
        return complete(generated(m -> {
            m.visitVarInsn(Opcodes.ALOAD, 0);
            m.visitVarInsn(Opcodes.ALOAD, 1);
            for (int i = 0; i < count; i++) {
                m.visitLdcInsn("a");
                m.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/String", "concat",
                        "(Ljava/lang/String;)Ljava/lang/String;", false);
            }
            execute(m);
        }));
    }

    private static ParsedClass builderChain(int count) {
        return complete(generated(m -> {
            m.visitVarInsn(Opcodes.ALOAD, 0);
            m.visitTypeInsn(Opcodes.NEW, "java/lang/StringBuilder");
            m.visitInsn(Opcodes.DUP);
            m.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/StringBuilder", "<init>", "()V", false);
            m.visitVarInsn(Opcodes.ALOAD, 1);
            m.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/StringBuilder", "append",
                    "(Ljava/lang/String;)Ljava/lang/StringBuilder;", false);
            for (int i = 0; i < count; i++) {
                m.visitLdcInsn("a");
                m.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/StringBuilder", "append",
                        "(Ljava/lang/String;)Ljava/lang/StringBuilder;", false);
            }
            m.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/StringBuilder", "toString", "()Ljava/lang/String;",
                    false);
            execute(m);
        }));
    }

    @Test
    void theSqlArgumentIsTheFirstStringEvenWhenItIsNotTheFirstParameter() {
        ParsedClass parsed = complete(generated(m -> {
            m.visitInsn(Opcodes.ACONST_NULL);
            m.visitInsn(Opcodes.ACONST_NULL);
            m.visitVarInsn(Opcodes.ALOAD, 1);
            m.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "org/springframework/jdbc/core/JdbcTemplate", "execute",
                    "(Ljava/lang/Object;Ljava/lang/String;)V", false);
        }));
        assertEquals(1, parsed.sqlFlows().size());
        assertEquals("org.springframework.jdbc.core.JdbcTemplate", parsed.sqlFlows().get(0).sinkOwner());
    }

    @Test
    void aConcatenationWithoutConstantsStillReachesTheDatabase() {
        Handle makeConcat = new Handle(Opcodes.H_INVOKESTATIC, "java/lang/invoke/StringConcatFactory", "makeConcat",
                "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/invoke/MethodType;)"
                        + "Ljava/lang/invoke/CallSite;",
                false);
        ParsedClass parsed = complete(generated(m -> {
            m.visitVarInsn(Opcodes.ALOAD, 0);
            m.visitVarInsn(Opcodes.ALOAD, 1);
            m.visitInvokeDynamicInsn("makeConcat", "(Ljava/lang/String;)Ljava/lang/String;", makeConcat);
            execute(m);
        }));
        assertEquals(1, parsed.sqlFlows().size());
        assertEquals(0, parsed.flowMethodsSkipped());
    }

    @Test
    void theGlobalCapOnRecordedCallsIsReportedAsSkipped() {
        List<ParsedClass> parsed = new java.util.ArrayList<>();
        for (int cls = 0; cls < 11; cls++) {
            ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
            writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "x/Gen" + cls, null, "java/lang/Object", null);
            for (int method = 0; method < 3; method++) {
                MethodVisitor m = writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "m" + method, SIGNATURE,
                        null, null);
                m.visitCode();
                for (int i = 0; i < 6_300; i++) {
                    m.visitVarInsn(Opcodes.ALOAD, 1);
                    m.visitMethodInsn(Opcodes.INVOKESTATIC, "x/Other", "f", "(Ljava/lang/String;)V", false);
                }
                m.visitInsn(Opcodes.RETURN);
                m.visitMaxs(0, 0);
                m.visitEnd();
            }
            writer.visitEnd();
            parsed.add(new ClassFileParser().parse(writer.toByteArray(), "x/Gen" + cls + ".class",
                    ClassOrigin.APPLICATION, null, s -> false, new ParseBudget(10_000_000, 10_000_000)));
        }
        int skipped = SqlFlowPass.complete(parsed).stream().mapToInt(ParsedClass::flowMethodsSkipped).sum();
        assertEquals(1, skipped);
    }

    @Test
    void aClassIsKeptForTheSecondPassOnlyWhenItCallsASinkOrTheArtifactWithText() {
        ParsedClass numeric = parse(generated(m -> {
            m.visitInsn(Opcodes.ICONST_1);
            m.visitMethodInsn(Opcodes.INVOKESTATIC, "x/Other", "f", "(I)V", false);
        }));
        assertNull(numeric.retained());
        ParsedClass framework = parse(generated(m -> {
            m.visitVarInsn(Opcodes.ALOAD, 1);
            m.visitMethodInsn(Opcodes.INVOKESTATIC, "java/lang/Integer", "parseInt", "(Ljava/lang/String;)I", false);
            m.visitInsn(Opcodes.POP);
        }));
        assertNull(framework.retained());
        ParsedClass nothing = parse(generated(m -> {
        }));
        assertNull(nothing.retained());
        ParsedClass text = parse(generated(m -> {
            m.visitVarInsn(Opcodes.ALOAD, 1);
            m.visitMethodInsn(Opcodes.INVOKESTATIC, "x/Other", "f", "(Ljava/lang/String;)V", false);
        }));
        assertNotNull(text.retained());
    }

    @Test
    void aHelperThatIgnoresItsParameterAfterConstantEvaluationPassesNothingOn() {
        assertTrue(fixture("fixtures/sqlflow/PrunedSummary").sqlFlows().isEmpty());
    }
}
