package dev.nexus.bytecode;

import dev.nexus.domain.AnnotationInfo;
import dev.nexus.domain.Bootstrap;
import dev.nexus.domain.CallSite;
import dev.nexus.domain.ClassInfo;
import dev.nexus.domain.ClassOrigin;
import dev.nexus.domain.FlowRules;
import dev.nexus.domain.EnumConstant;
import dev.nexus.domain.FieldInfo;
import dev.nexus.domain.MethodId;
import dev.nexus.domain.MethodInfo;
import dev.nexus.domain.StringConstant;
import dev.nexus.domain.TypeName;
import java.lang.reflect.Array;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Consumer;
import java.util.function.Predicate;
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.FieldVisitor;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

/**
 * Maps a class file to the domain model by visiting it with ASM. The bytes are only read: no class is defined,
 * loaded or initialized, and no frames are computed.
 */
public final class ClassFileParser {

    private static final int API = Opcodes.ASM9;

    private final FlowRules rules;

    public ClassFileParser() {
        this(FlowRules.none());
    }

    public ClassFileParser(FlowRules rules) {
        this.rules = rules;
    }
    private static final int MAX_ANNOTATION_DEPTH = 16;

    /**
     * @param retainString decides which string constants are kept for later analysis; all others are discarded
     *                     immediately so literals are not accumulated
     * @param budget       shared cap on call sites and retained strings; excess items are dropped and flagged
     * @throws ClassParseException when the bytes are not a class file this version can read
     */
    public ParsedClass parse(byte[] bytes, String entry, ClassOrigin origin, Integer release,
            Predicate<String> retainString, ParseBudget budget) {
        if (bytes.length < 10 || bytes[0] != (byte) 0xCA || bytes[1] != (byte) 0xFE || bytes[2] != (byte) 0xBA
                || bytes[3] != (byte) 0xBE) {
            throw new ClassParseException("not a class file (magic number missing)");
        }
        int major = ((bytes[6] & 0xFF) << 8) | (bytes[7] & 0xFF);
        try {
            ClassCollector collector = new ClassCollector(entry, origin, release, retainString, budget, rules);
            new ClassReader(bytes).accept(collector, ClassReader.SKIP_FRAMES);
            return collector.result(bytes);
        } catch (ClassParseException e) {
            throw e;
        } catch (IllegalArgumentException e) {
            // ASM words this as "Unsupported class file major version N" or "... file version N.M" depending on release.
            if (String.valueOf(e.getMessage()).startsWith("Unsupported class file")) {
                throw new ClassParseException("class file major version " + major + " is not supported by the"
                        + " bundled ASM");
            }
            throw new ClassParseException("class file is malformed (" + e.getClass().getSimpleName() + ")");
        } catch (RuntimeException | StackOverflowError | AssertionError e) {
            // ASM reports some impossible descriptors with an AssertionError instead of an exception.
            throw new ClassParseException("class file is malformed (" + e.getClass().getSimpleName() + ")");
        }
    }

    static String dotted(String internalName) {
        return internalName == null ? null : internalName.replace('/', '.');
    }

    private static final class ClassCollector extends ClassVisitor {

        private final String entry;
        private final ClassOrigin origin;
        private final Integer release;
        private final Predicate<String> retainString;
        private final ParseBudget budget;

        private final TreeSet<String> types = new TreeSet<>();
        private final List<AnnotationInfo> annotations = new ArrayList<>();
        private final List<FieldInfo> fields = new ArrayList<>();
        private final List<MethodInfo> methods = new ArrayList<>();
        private final List<CallSite> callSites = new ArrayList<>();
        private final List<StringConstant> strings = new ArrayList<>();

        private String name;
        private int major;
        private int minor;
        private int access;
        private String superName;
        private List<String> interfaces = List.of();
        private String signature;
        private String sourceFile;

        private final FlowRules rules;

        ClassCollector(String entry, ClassOrigin origin, Integer release, Predicate<String> retainString,
                ParseBudget budget, FlowRules rules) {
            super(API);
            this.rules = rules;
            this.entry = entry;
            this.origin = origin;
            this.release = release;
            this.retainString = retainString;
            this.budget = budget;
        }

        ParsedClass result(byte[] bytes) {
            if (name == null) {
                throw new ClassParseException("class file declares no class");
            }
            types.remove(name);
            ClassInfo info = new ClassInfo(entry, origin, release, name, major, minor,
                    access & Modifiers.CLASS_FILE_MASK, Modifiers.ofClass(access), superName, interfaces, signature,
                    sourceFile, List.copyOf(annotations), List.copyOf(fields), List.copyOf(methods),
                    List.copyOf(types));
            if (origin == ClassOrigin.LIBRARY) {
                return new ParsedClass(info, List.copyOf(callSites), List.copyOf(strings));
            }
            return scanFlows(bytes, info).withObservations(SecurityScanner.scan(bytes, entry));
        }

        private ParsedClass scanFlows(byte[] bytes, ClassInfo info) {
            SqlFlowScanner scanner = new SqlFlowScanner(rules);
            SqlFlowScanner.Prepared prepared = scanner.prepare(bytes);
            if (!prepared.hasSinks() && !prepared.hasOtherSinks()) {
                return new ParsedClass(info, List.copyOf(callSites), List.copyOf(strings), List.of(),
                        prepared.skipped(), prepared.summaries(), null);
            }
            boolean kept = prepared.hasSinks() ? budget.takeRetainedBytes(bytes.length)
                    : budget.takeRetainedOtherBytes(bytes.length);
            if (kept) {
                return new ParsedClass(info, List.copyOf(callSites), List.copyOf(strings), List.of(),
                        prepared.skipped(), prepared.summaries(), new RetainedClass(bytes, entry, rules));
            }
            // Over the retention cap: only flows inside one method are found, so the lost cross-class work is counted.
            SqlFlowScanner.Result now = scanner.scan(bytes, entry, Map.of());
            return new ParsedClass(info, List.copyOf(callSites), List.copyOf(strings), now.flows(),
                    now.skippedMethods() + prepared.skipped() + 1, prepared.summaries(), null);
        }

        @Override
        public void visit(int version, int access, String name, String signature, String superName,
                String[] interfaces) {
            this.major = version & 0xFFFF;
            this.minor = version >>> 16;
            this.access = access;
            this.name = dotted(name);
            this.signature = signature;
            this.superName = dotted(superName);
            List<String> declared = new ArrayList<>();
            if (interfaces != null) {
                for (String itf : interfaces) {
                    declared.add(dotted(itf));
                    addInternal(itf);
                }
            }
            this.interfaces = List.copyOf(declared);
            addInternal(superName);
        }

        @Override
        public void visitSource(String source, String debug) {
            this.sourceFile = source;
        }

        @Override
        public AnnotationVisitor visitAnnotation(String descriptor, boolean visible) {
            addDescriptor(descriptor);
            return new AnnotationCollector(descriptor, visible, 0, annotations::add);
        }

        @Override
        public FieldVisitor visitField(int access, String name, String descriptor, String signature, Object value) {
            addDescriptor(descriptor);
            List<AnnotationInfo> fieldAnnotations = new ArrayList<>();
            return new FieldVisitor(API) {
                @Override
                public AnnotationVisitor visitAnnotation(String annotationDescriptor, boolean visible) {
                    addDescriptor(annotationDescriptor);
                    return new AnnotationCollector(annotationDescriptor, visible, 0, fieldAnnotations::add);
                }

                @Override
                public void visitEnd() {
                    fields.add(new FieldInfo(name, descriptor, signature, access & Modifiers.CLASS_FILE_MASK,
                            Modifiers.ofField(access), List.copyOf(fieldAnnotations)));
                }
            };
        }

        @Override
        public MethodVisitor visitMethod(int access, String name, String descriptor, String signature,
                String[] exceptions) {
            addMethodDescriptor(descriptor);
            List<String> declared = new ArrayList<>();
            if (exceptions != null) {
                for (String exception : exceptions) {
                    declared.add(dotted(exception));
                    addInternal(exception);
                }
            }
            return new MethodCollector(access, name, descriptor, signature, List.copyOf(declared));
        }

        private void addInternal(String internalName) {
            if (internalName == null) {
                return;
            }
            addType(Type.getObjectType(internalName));
        }

        private void addDescriptor(String descriptor) {
            if (descriptor != null) {
                addType(Type.getType(descriptor));
            }
        }

        private void addMethodDescriptor(String descriptor) {
            for (Type argument : Type.getArgumentTypes(descriptor)) {
                addType(argument);
            }
            addType(Type.getReturnType(descriptor));
        }

        private void addType(Type type) {
            Type element = type.getSort() == Type.ARRAY ? type.getElementType() : type;
            if (element.getSort() == Type.OBJECT) {
                types.add(dotted(element.getInternalName()));
            } else if (element.getSort() == Type.METHOD) {
                addMethodDescriptor(element.getDescriptor());
            }
        }

        private final class MethodCollector extends MethodVisitor {

            private final int methodAccess;
            private final String methodName;
            private final String descriptor;
            private final String methodSignature;
            private final List<String> exceptions;
            private final List<AnnotationInfo> methodAnnotations = new ArrayList<>();
            private final MethodId id;

            private Object annotationDefault;
            private boolean hasCode;
            private int ordinal;
            private Integer currentLine;
            private Integer firstLine;

            MethodCollector(int access, String name, String descriptor, String signature, List<String> exceptions) {
                super(API);
                this.methodAccess = access;
                this.methodName = name;
                this.descriptor = descriptor;
                this.methodSignature = signature;
                this.exceptions = exceptions;
                this.id = new MethodId(entry, ClassCollector.this.name, name, descriptor);
            }

            @Override
            public AnnotationVisitor visitAnnotation(String annotationDescriptor, boolean visible) {
                addDescriptor(annotationDescriptor);
                return new AnnotationCollector(annotationDescriptor, visible, 0, methodAnnotations::add);
            }

            @Override
            public AnnotationVisitor visitAnnotationDefault() {
                return AnnotationCollector.forSingleValue(value -> annotationDefault = value);
            }

            @Override
            public void visitCode() {
                hasCode = true;
            }

            @Override
            public void visitLineNumber(int line, Label start) {
                currentLine = line;
                if (firstLine == null) {
                    firstLine = line;
                }
            }

            @Override
            public void visitInsn(int opcode) {
                ordinal++;
            }

            @Override
            public void visitIntInsn(int opcode, int operand) {
                ordinal++;
            }

            @Override
            public void visitVarInsn(int opcode, int varIndex) {
                ordinal++;
            }

            @Override
            public void visitTypeInsn(int opcode, String type) {
                addInternal(type);
                ordinal++;
            }

            @Override
            public void visitFieldInsn(int opcode, String owner, String name, String fieldDescriptor) {
                addInternal(owner);
                addDescriptor(fieldDescriptor);
                ordinal++;
            }

            @Override
            public void visitMethodInsn(int opcode, String owner, String name, String methodDescriptor,
                    boolean isInterface) {
                addInternal(owner);
                addMethodDescriptor(methodDescriptor);
                if (budget.takeCallSite()) {
                    callSites.add(new CallSite(id, ordinal, currentLine, opcodeName(opcode), dotted(owner), name,
                            methodDescriptor, null));
                }
                ordinal++;
            }

            @Override
            public void visitInvokeDynamicInsn(String name, String callDescriptor, Handle bootstrapMethod,
                    Object... bootstrapArguments) {
                addMethodDescriptor(callDescriptor);
                addInternal(bootstrapMethod.getOwner());
                List<String> handles = new ArrayList<>();
                for (Object argument : bootstrapArguments) {
                    if (argument instanceof Handle handle) {
                        addInternal(handle.getOwner());
                        handles.add(dotted(handle.getOwner()) + "#" + handle.getName() + handle.getDesc());
                    } else if (argument instanceof Type type) {
                        addType(type);
                    }
                }
                if (budget.takeCallSite()) {
                    Bootstrap bootstrap = new Bootstrap(dotted(bootstrapMethod.getOwner()),
                            bootstrapMethod.getName(), bootstrapMethod.getDesc(), List.copyOf(handles));
                    callSites.add(new CallSite(id, ordinal, currentLine, "INVOKEDYNAMIC", null, name,
                            callDescriptor, bootstrap));
                }
                ordinal++;
            }

            @Override
            public void visitJumpInsn(int opcode, Label label) {
                ordinal++;
            }

            @Override
            public void visitLdcInsn(Object value) {
                if (value instanceof String text) {
                    if (retainString.test(text) && budget.takeString()) {
                        strings.add(new StringConstant(id, ordinal, currentLine, text));
                    }
                } else if (value instanceof Type type) {
                    addType(type);
                }
                ordinal++;
            }

            @Override
            public void visitIincInsn(int varIndex, int increment) {
                ordinal++;
            }

            @Override
            public void visitTableSwitchInsn(int min, int max, Label dflt, Label... labels) {
                ordinal++;
            }

            @Override
            public void visitLookupSwitchInsn(Label dflt, int[] keys, Label[] labels) {
                ordinal++;
            }

            @Override
            public void visitMultiANewArrayInsn(String arrayDescriptor, int numDimensions) {
                addDescriptor(arrayDescriptor);
                ordinal++;
            }

            @Override
            public void visitTryCatchBlock(Label start, Label end, Label handler, String type) {
                addInternal(type);
            }

            @Override
            public void visitEnd() {
                methods.add(new MethodInfo(methodName, descriptor, methodSignature,
                        methodAccess & Modifiers.CLASS_FILE_MASK, Modifiers.ofMethod(methodAccess), exceptions,
                        List.copyOf(methodAnnotations), hasCode, ordinal, firstLine, annotationDefault));
            }

            private static String opcodeName(int opcode) {
                return switch (opcode) {
                    case Opcodes.INVOKEVIRTUAL -> "INVOKEVIRTUAL";
                    case Opcodes.INVOKESPECIAL -> "INVOKESPECIAL";
                    case Opcodes.INVOKESTATIC -> "INVOKESTATIC";
                    case Opcodes.INVOKEINTERFACE -> "INVOKEINTERFACE";
                    default -> throw new ClassParseException("unexpected invocation opcode " + opcode);
                };
            }
        }
    }

    /** Collects one annotation, or one array value when {@code descriptor} is null. */
    private static final class AnnotationCollector extends AnnotationVisitor {

        private final String descriptor;
        private final boolean visible;
        private final int depth;
        private final Consumer<AnnotationInfo> onAnnotation;
        private final Consumer<List<Object>> onArray;
        private final Map<String, Object> values = new TreeMap<>();
        private final List<Object> elements = new ArrayList<>();

        AnnotationCollector(String descriptor, boolean visible, int depth, Consumer<AnnotationInfo> onAnnotation) {
            this(descriptor, visible, depth, onAnnotation, null);
        }

        /** Collects the one unnamed value of an AnnotationDefault attribute. */
        static AnnotationCollector forSingleValue(Consumer<Object> onValue) {
            return new AnnotationCollector(null, true, 0, null, values -> onValue.accept(values.get(0)));
        }

        private AnnotationCollector(String descriptor, boolean visible, int depth,
                Consumer<AnnotationInfo> onAnnotation, Consumer<List<Object>> onArray) {
            super(API);
            if (depth > MAX_ANNOTATION_DEPTH) {
                throw new ClassParseException("annotation nesting is deeper than " + MAX_ANNOTATION_DEPTH);
            }
            this.descriptor = descriptor;
            this.visible = visible;
            this.depth = depth;
            this.onAnnotation = onAnnotation;
            this.onArray = onArray;
        }

        @Override
        public void visit(String name, Object value) {
            store(name, convert(value));
        }

        @Override
        public void visitEnum(String name, String enumDescriptor, String value) {
            store(name, new EnumConstant(Type.getType(enumDescriptor).getClassName(), value));
        }

        @Override
        public AnnotationVisitor visitAnnotation(String name, String nestedDescriptor) {
            return new AnnotationCollector(nestedDescriptor, visible, depth + 1, nested -> store(name, nested));
        }

        @Override
        public AnnotationVisitor visitArray(String name) {
            return new AnnotationCollector(null, visible, depth + 1, null, array -> store(name, array));
        }

        @Override
        public void visitEnd() {
            if (onArray != null) {
                onArray.accept(Collections.unmodifiableList(new ArrayList<>(elements)));
            } else {
                onAnnotation.accept(new AnnotationInfo(Type.getType(descriptor).getClassName(), descriptor, visible,
                        Collections.unmodifiableMap(new TreeMap<>(values))));
            }
        }

        private void store(String name, Object value) {
            if (onArray != null) {
                elements.add(value);
            } else if (name != null) {
                values.put(name, value);
            }
        }

        private static Object convert(Object value) {
            if (value instanceof Type type) {
                return new TypeName(type.getClassName());
            }
            if (value instanceof Character character) {
                return String.valueOf(character);
            }
            if (value != null && value.getClass().isArray()) {
                List<Object> list = new ArrayList<>();
                for (int i = 0; i < Array.getLength(value); i++) {
                    list.add(convert(Array.get(value, i)));
                }
                return Collections.unmodifiableList(list);
            }
            return value;
        }
    }
}
