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
import dev.nexus.domain.MethodInfo;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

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
    void defaultValuesOfAnnotationAttributesAreKeptInTheShapeOfAnnotationValues() {
        ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V21, Opcodes.ACC_PUBLIC | Opcodes.ACC_INTERFACE | Opcodes.ACC_ABSTRACT
                | Opcodes.ACC_ANNOTATION, "app/Marker", null, "java/lang/Object",
                new String[] {"java/lang/annotation/Annotation"});
        int flags = Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT;
        AnnotationVisitor text = writer.visitMethod(flags, "text", "()Ljava/lang/String;", null, null)
                .visitAnnotationDefault();
        text.visit(null, "plain");
        text.visitEnd();
        AnnotationVisitor list = writer.visitMethod(flags, "list", "()[Ljava/lang/String;", null, null)
                .visitAnnotationDefault();
        AnnotationVisitor elements = list.visitArray(null);
        elements.visit(null, "a");
        elements.visit(null, "b");
        elements.visitEnd();
        list.visitEnd();
        AnnotationVisitor level = writer.visitMethod(flags, "level", "()Lapp/Level;", null, null)
                .visitAnnotationDefault();
        level.visitEnum(null, "Lapp/Level;", "HIGH");
        level.visitEnd();
        AnnotationVisitor type = writer.visitMethod(flags, "type", "()Ljava/lang/Class;", null, null)
                .visitAnnotationDefault();
        type.visit(null, Type.getObjectType("app/Target"));
        type.visitEnd();
        writer.visitMethod(flags, "required", "()I", null, null).visitEnd();
        writer.visitEnd();

        ClassInfo info = parse(writer.toByteArray(), KEEP_ALL, new ParseBudget(1, 1)).info();

        assertEquals(List.of("text=plain", "list=[a, b]", "level=EnumConstant[typeName=app.Level, constant=HIGH]",
                "type=TypeName[name=app.Target]", "required=null"),
                info.methods().stream().map(m -> m.name() + "=" + m.annotationDefault()).toList());
        assertThrows(UnsupportedOperationException.class,
                () -> ((List<?>) info.methods().get(1).annotationDefault()).clear());
    }

    @Test
    void annotationDefaultWithoutAValueIsRejectedAsMalformed() {
        ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V21, Opcodes.ACC_PUBLIC | Opcodes.ACC_INTERFACE | Opcodes.ACC_ABSTRACT
                | Opcodes.ACC_ANNOTATION, "app/Marker", null, "java/lang/Object", null);
        writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, "empty", "()I", null, null)
                .visitAnnotationDefault().visitEnd();
        writer.visitEnd();
        byte[] bytes = writer.toByteArray();

        assertThrows(ClassParseException.class, () -> parse(bytes, KEEP_ALL, new ParseBudget(1, 1)));
    }

    @Test
    void defaultOfACompiledAnnotationAttributeIsRead() {
        ClassInfo aliased = parse(Fixtures.classBytes("fixtures/web/AliasedGet"), KEEP_ALL, new ParseBudget(1, 1))
                .info();
        ClassInfo audited = parse(Fixtures.classBytes(Fixtures.AUDITED_GET), KEEP_ALL, new ParseBudget(1, 1)).info();

        assertEquals(List.of(), aliased.methods().get(0).annotationDefault());
        assertEquals("", audited.methods().get(0).annotationDefault());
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

    @Test
    void everySourceOfATypeReferenceIsRecordedAndEveryInstructionAdvancesTheOrdinal() {
        ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER, "t/Self", null, "t/Sup",
                new String[] {"t/Itf"});
        writer.visitAnnotation("Lt/ClassAnn;", true).visitEnd();
        MethodVisitor method = writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "run",
                "(Lt/Arg;)Lt/Ret;", null, new String[] {"t/Exc"});
        method.visitAnnotation("Lt/MethAnn;", true).visitEnd();
        method.visitCode();
        Label start = new Label();
        Label end = new Label();
        method.visitTryCatchBlock(start, end, end, "t/Caught");
        method.visitLabel(start);
        method.visitTypeInsn(Opcodes.NEW, "t/New");
        method.visitFieldInsn(Opcodes.GETSTATIC, "t/FOwner", "field", "Lt/FType;");
        method.visitMethodInsn(Opcodes.INVOKESTATIC, "t/MOwner", "call", "(Lt/MArg;)Lt/MRet;", false);
        method.visitInvokeDynamicInsn("dyn", "(Lt/IArg;)Lt/IRet;",
                new Handle(Opcodes.H_INVOKESTATIC, "t/Boot", "bootstrap", "()V", false),
                new Handle(Opcodes.H_INVOKESTATIC, "t/HOwner", "target", "()V", false),
                Type.getType("Lt/TArg;"), Type.getMethodType("(Lt/MtArg;)V"));
        method.visitLdcInsn("kept");
        method.visitLdcInsn(Type.getType("Lt/Ldc;"));
        method.visitLdcInsn("last");
        method.visitMultiANewArrayInsn("[[Lt/Multi;", 2);
        method.visitLabel(end);
        method.visitInsn(Opcodes.RETURN);
        method.visitMaxs(0, 0);
        method.visitEnd();
        writer.visitEnd();

        ParsedClass parsed = parse(writer.toByteArray(), KEEP_ALL, new ParseBudget(100, 100));

        assertEquals(Set.of("t.Sup", "t.Itf", "t.ClassAnn", "t.Arg", "t.Ret", "t.Exc", "t.MethAnn", "t.Caught",
                "t.New", "t.FOwner", "t.FType", "t.MOwner", "t.MArg", "t.MRet", "t.IArg", "t.IRet", "t.Boot",
                "t.HOwner", "t.TArg", "t.MtArg", "t.Ldc", "t.Multi"), Set.copyOf(parsed.info().referencedTypes()));
        assertEquals(List.of("INVOKESTATIC@2", "INVOKEDYNAMIC@3"), parsed.callSites().stream()
                .map(site -> site.opcode() + "@" + site.instructionOrdinal()).toList());
        assertEquals(List.of("t.HOwner#target()V"), parsed.callSites().get(1).bootstrap().methodHandles());
        assertEquals(List.of("kept@4", "last@6"), parsed.strings().stream()
                .map(constant -> constant.value() + "@" + constant.instructionOrdinal()).toList());
        assertEquals(9, Fixtures.method(parsed.info(), "run", "(Lt/Arg;)Lt/Ret;").instructionCount());
    }

    @Test
    void accessFlagsAreNamedPerKindAndPseudoFlagsStayOutOfTheStoredValue() {
        int classFlags = Opcodes.ACC_PUBLIC | Opcodes.ACC_PROTECTED | Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC
                | Opcodes.ACC_FINAL | Opcodes.ACC_ABSTRACT | Opcodes.ACC_INTERFACE | Opcodes.ACC_ANNOTATION
                | Opcodes.ACC_ENUM | Opcodes.ACC_RECORD | Opcodes.ACC_MODULE | Opcodes.ACC_SYNTHETIC
                | Opcodes.ACC_DEPRECATED;
        int fieldFlags = Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC | Opcodes.ACC_FINAL | Opcodes.ACC_VOLATILE
                | Opcodes.ACC_TRANSIENT | Opcodes.ACC_ENUM | Opcodes.ACC_SYNTHETIC | Opcodes.ACC_DEPRECATED;
        int methodFlags = Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC | Opcodes.ACC_FINAL | Opcodes.ACC_ABSTRACT
                | Opcodes.ACC_SYNCHRONIZED | Opcodes.ACC_NATIVE | Opcodes.ACC_STRICT | Opcodes.ACC_BRIDGE
                | Opcodes.ACC_VARARGS | Opcodes.ACC_SYNTHETIC | Opcodes.ACC_DEPRECATED;
        ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V17, classFlags, "flags/All", null, "java/lang/Object", null);
        writer.visitField(fieldFlags, "field", "I", null, null).visitEnd();
        writer.visitMethod(methodFlags, "method", "()V", null, null).visitEnd();
        writer.visitEnd();

        ClassInfo info = parse(writer.toByteArray(), KEEP_ALL, new ParseBudget(1, 1)).info();
        FieldInfo field = info.fields().get(0);
        MethodInfo method = info.methods().get(0);

        assertEquals(List.of("public", "protected", "private", "static", "final", "abstract", "interface",
                "annotation", "enum", "record", "module", "synthetic", "deprecated"), info.modifiers());
        assertEquals(List.of("public", "static", "final", "volatile", "transient", "enum", "synthetic",
                "deprecated"), field.modifiers());
        assertEquals(List.of("public", "static", "final", "abstract", "synchronized", "native", "strictfp",
                "bridge", "varargs", "synthetic", "deprecated"), method.modifiers());
        assertEquals(classFlags & 0xFFFF, info.accessFlags());
        assertEquals(fieldFlags & 0xFFFF, field.accessFlags());
        assertEquals(methodFlags & 0xFFFF, method.accessFlags());
    }

    @Test
    void majorAndMinorVersionAreReadSeparately() {
        ClassWriter writer = new ClassWriter(0);
        writer.visit((3 << 16) | Opcodes.V1_8, Opcodes.ACC_PUBLIC, "v/Old", null, "java/lang/Object", null);
        writer.visitEnd();

        ClassInfo info = parse(writer.toByteArray(), KEEP_ALL, new ParseBudget(1, 1)).info();

        assertEquals(52, info.majorVersion());
        assertEquals(3, info.minorVersion());
    }

    @Test
    void headerChecksNameTheActualProblem() {
        byte[] valid = Fixtures.classBytes(INSTRUCTIONS);

        byte[] nineBytes = Arrays.copyOf(valid, 9);
        assertEquals("not a class file (magic number missing)", assertThrows(ClassParseException.class,
                () -> parse(nineBytes, KEEP_ALL, new ParseBudget(1, 1))).getMessage());

        byte[] tenBytes = Arrays.copyOf(valid, 10);
        assertTrue(assertThrows(ClassParseException.class,
                () -> parse(tenBytes, KEEP_ALL, new ParseBudget(1, 1))).getMessage()
                .startsWith("class file is malformed"));

        byte[] highVersion = valid.clone();
        highVersion[6] = 1;
        highVersion[7] = 0;
        assertEquals("class file major version 256 is not supported by the bundled ASM",
                assertThrows(ClassParseException.class,
                        () -> parse(highVersion, KEEP_ALL, new ParseBudget(1, 1))).getMessage());
    }

    /** Found by fuzzing: ASM signals this with an AssertionError, which is not a RuntimeException. */
    @Test
    void annotationWhoseTypeIsAMethodDescriptorIsReportedAsMalformed() {
        ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER, "bad/Annotated", null, "java/lang/Object",
                null);
        writer.visitAnnotation("()V", true).visitEnd();
        writer.visitEnd();

        ClassParseException failure = assertThrows(ClassParseException.class,
                () -> parse(writer.toByteArray(), KEEP_ALL, new ParseBudget(1, 1)));
        assertEquals("class file is malformed (AssertionError)", failure.getMessage());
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
