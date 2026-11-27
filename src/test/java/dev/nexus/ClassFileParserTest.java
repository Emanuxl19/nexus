package dev.nexus;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.nexus.bytecode.ClassFileParser;
import dev.nexus.bytecode.ClassParseException;
import dev.nexus.bytecode.ParseBudget;
import dev.nexus.bytecode.ParsedClass;
import dev.nexus.domain.AnnotationInfo;
import dev.nexus.domain.CallSite;
import dev.nexus.domain.ClassInfo;
import dev.nexus.domain.ClassOrigin;
import dev.nexus.domain.FieldInfo;
import dev.nexus.domain.StringConstant;
import dev.nexus.testing.Fixtures;
import java.util.List;
import java.util.function.Predicate;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;

/** The parser called directly, on instruction families and on class files no compiler would produce. */
class ClassFileParserTest {

    private static final String INSTRUCTIONS = "fixtures/meta/Instructions";
    private static final Predicate<String> KEEP_ALL = text -> true;

    private final ClassFileParser parser = new ClassFileParser();

    @Test
    void everyInstructionFamilyIsCountedOnce() {
        ClassInfo info = parse(Fixtures.classBytes(INSTRUCTIONS), KEEP_ALL, new ParseBudget(100, 100)).info();

        assertEquals(10, Fixtures.method(info, "dense", "(I)I").instructionCount());
        assertEquals(10, Fixtures.method(info, "sparse", "(I)I").instructionCount());
        assertEquals(4, Fixtures.method(info, "grid", "()[[Ljava/util/BitSet;").instructionCount());
        assertEquals(12, Fixtures.method(info, "loop", "(I)I").instructionCount());
        assertTrue(info.referencedTypes().contains("java.util.BitSet"));
        assertFalse(info.referencedTypes().contains("fixtures.meta.Instructions"));
    }

    @Test
    void fieldAnnotationsAreKeptWithTheField() {
        ClassInfo info = parse(Fixtures.classBytes(INSTRUCTIONS), KEEP_ALL, new ParseBudget(100, 100)).info();

        FieldInfo marked = info.fields().stream().filter(f -> f.name().equals("marked")).findFirst().orElseThrow();
        assertEquals(List.of("java.lang.Deprecated"),
                marked.annotations().stream().map(AnnotationInfo::typeName).toList());
        assertTrue(info.referencedTypes().contains("java.lang.Deprecated"));
    }

    @Test
    void constantBootstrapArgumentsAreDroppedAndFinallyHandlersAddNoType() {
        ParsedClass parsed = parse(Fixtures.classBytes(INSTRUCTIONS), KEEP_ALL, new ParseBudget(100, 100));

        CallSite concat = parsed.callSites().stream()
                .filter(site -> site.opcode().equals("INVOKEDYNAMIC")).findFirst().orElseThrow();
        assertEquals("makeConcatWithConstants", concat.name());
        assertNull(concat.owner());
        assertEquals("java.lang.invoke.StringConcatFactory", concat.bootstrap().owner());
        assertEquals(List.of(), concat.bootstrap().methodHandles());
        assertFalse(parsed.info().referencedTypes().contains("java.lang.Throwable"));
    }

    @Test
    void retainedStringsStopAtTheBudgetAndTheCutIsFlagged() {
        ParseBudget budget = new ParseBudget(100, 1);
        ParsedClass parsed = parse(Fixtures.classBytes(INSTRUCTIONS), KEEP_ALL, budget);

        assertEquals(List.of("first literal"), parsed.strings().stream().map(StringConstant::value).toList());
        assertTrue(budget.exceeded());
    }

    @Test
    void stringsRejectedByThePredicateDoNotSpendTheBudget() {
        ParseBudget budget = new ParseBudget(100, 1);
        ParsedClass parsed = parse(Fixtures.classBytes(INSTRUCTIONS), text -> text.startsWith("second"), budget);

        assertEquals(List.of("second literal"), parsed.strings().stream().map(StringConstant::value).toList());
        assertFalse(budget.exceeded());
    }

    @Test
    void callSitesStopAtTheBudgetAndTheCutIsFlagged() {
        ParseBudget budget = new ParseBudget(1, 100);
        ParsedClass parsed = parse(Fixtures.classBytes(INSTRUCTIONS), KEEP_ALL, budget);

        assertEquals(1, parsed.callSites().size());
        assertTrue(budget.exceeded());
    }

    @Test
    void annotationNestingIsAcceptedUpToTheLimitAndRejectedBeyondIt() {
        ParsedClass atLimit = parse(nestedAnnotations(16), KEEP_ALL, new ParseBudget(1, 1));
        assertEquals(1, atLimit.info().annotations().size());

        ClassParseException failure = assertThrows(ClassParseException.class,
                () -> parse(nestedAnnotations(17), KEEP_ALL, new ParseBudget(1, 1)));
        assertEquals("annotation nesting is deeper than 16", failure.getMessage());
    }

    @Test
    void classWithoutSuperclassIsParsed() {
        ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER, "root/Thing", null, null, null);
        writer.visitEnd();

        ClassInfo info = parse(writer.toByteArray(), KEEP_ALL, new ParseBudget(1, 1)).info();

        assertEquals("root.Thing", info.name());
        assertNull(info.superName());
        assertEquals(List.of(), info.interfaces());
        assertEquals(List.of(), info.referencedTypes());
    }

    @Test
    void invalidDescriptorIsReportedAsMalformed() {
        ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER, "bad/Field", null, "java/lang/Object",
                null);
        writer.visitField(Opcodes.ACC_PUBLIC, "broken", "?", null, null).visitEnd();
        writer.visitEnd();

        ClassParseException failure = assertThrows(ClassParseException.class,
                () -> parse(writer.toByteArray(), KEEP_ALL, new ParseBudget(1, 1)));
        assertEquals("class file is malformed (IllegalArgumentException)", failure.getMessage());
    }

    private ParsedClass parse(byte[] bytes, Predicate<String> retain, ParseBudget budget) {
        return parser.parse(bytes, "test.class", ClassOrigin.APPLICATION, null, retain, budget);
    }

    /** A class annotated with {@code levels} annotations nested one inside the other below the outer one. */
    private static byte[] nestedAnnotations(int levels) {
        ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER, "deep/Nest", null, "java/lang/Object",
                null);
        AnnotationVisitor outer = writer.visitAnnotation("Ldeep/A;", true);
        nest(outer, levels);
        outer.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static void nest(AnnotationVisitor parent, int remaining) {
        if (remaining == 0) {
            return;
        }
        AnnotationVisitor child = parent.visitAnnotation("inner", "Ldeep/A;");
        nest(child, remaining - 1);
        child.visitEnd();
    }
}
