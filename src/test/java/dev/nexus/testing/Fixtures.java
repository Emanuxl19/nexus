package dev.nexus.testing;

import dev.nexus.application.ArtifactAnalyzer;
import dev.nexus.domain.AnalysisOptions;
import dev.nexus.domain.AnalysisResult;
import dev.nexus.domain.ClassInfo;
import dev.nexus.domain.Diagnostic;
import dev.nexus.domain.MethodInfo;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Test artifacts. Fixture classes are compiled from src/test/java and read back as resource bytes; they are never
 * referenced as classes, so the test JVM does not load or initialize them.
 */
public final class Fixtures {

    public static final String SHAPE = "fixtures/simple/Shape";
    public static final String CIRCLE = "fixtures/simple/Circle";
    public static final String REGISTRY = "fixtures/simple/ShapeRegistry";
    public static final String CALL_KINDS = "fixtures/calls/CallKinds";
    public static final String ORDER_CONTROLLER = "fixtures/web/OrderController";
    public static final String ROOT_CONTROLLER = "fixtures/web/RootController";
    public static final String CONFLICT_CONTROLLER = "fixtures/web/ConflictController";
    public static final String AUDITED_GET = "fixtures/web/AuditedGet";
    public static final String CONTRACT_API = "fixtures/web/ContractApi";
    public static final String ORDER_REPOSITORY = "fixtures/data/OrderRepository";
    public static final String SIDE_EFFECT = "fixtures/hazard/SideEffect";

    public static final String WEIRD_CLASS = "weird/Çlass&\"|*_";
    public static final String WEIRD_METHOD = "m<script>\u0001";
    public static final String WEIRD_PATH = "/a|b/<x>&y`z";

    private static final String BOOT_CLASSES = "BOOT-INF/classes/";

    private Fixtures() {
    }

    public static byte[] classBytes(String internalName) {
        try (InputStream in = Fixtures.class.getResourceAsStream("/" + internalName + ".class")) {
            if (in == null) {
                throw new IllegalStateException("fixture class not compiled: " + internalName);
            }
            return in.readAllBytes();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static byte[] withoutDebugInfo(byte[] classBytes) {
        ClassWriter writer = new ClassWriter(0);
        new ClassReader(classBytes).accept(writer, ClassReader.SKIP_DEBUG);
        return writer.toByteArray();
    }

    /** A minimal class whose only member is a static int field, used to tell entry variants apart. */
    public static byte[] syntheticClass(String internalName, String markerField) {
        ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER, internalName, null, "java/lang/Object",
                null);
        writer.visitField(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, markerField, "I", null, null).visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    /** A class whose names and mapping path contain markup, Markdown and control characters. */
    public static byte[] weirdClass() {
        ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER, WEIRD_CLASS, null, "java/lang/Object",
                null);
        writer.visitAnnotation("Lorg/springframework/web/bind/annotation/RestController;", true).visitEnd();
        MethodVisitor method = writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, WEIRD_METHOD, "()V",
                null, null);
        AnnotationVisitor mapping = method.visitAnnotation("Lorg/springframework/web/bind/annotation/GetMapping;",
                true);
        AnnotationVisitor paths = mapping.visitArray("value");
        paths.visit(null, WEIRD_PATH);
        paths.visitEnd();
        mapping.visitEnd();
        method.visitCode();
        method.visitMethodInsn(Opcodes.INVOKESTATIC, "ext/Tag<b>", "do&it", "()V", false);
        method.visitInsn(Opcodes.RETURN);
        method.visitMaxs(0, 0);
        method.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    public static JarBuilder simpleJar() {
        return new JarBuilder()
                .manifest("Created-By: nexus-tests")
                .fixtureClass("", SHAPE)
                .fixtureClass("", CIRCLE)
                .fixtureClass("", REGISTRY);
    }

    public static byte[] libraryWithPom() {
        return new JarBuilder()
                .manifest()
                .add("META-INF/maven/com.acme/acme-core/pom.properties",
                        "groupId=com.acme\nartifactId=acme-core\nversion=1.4.2\n")
                .add("com/acme/core/Engine.class", syntheticClass("com/acme/core/Engine", "ENGINE"))
                .build();
    }

    public static byte[] libraryWithoutPom(String internalName) {
        return new JarBuilder()
                .manifest()
                .add(internalName + ".class", syntheticClass(internalName, "MARKER"))
                .build();
    }

    /** A Spring Boot style executable JAR holding every fixture class and four nested libraries. */
    public static JarBuilder bootJar() {
        return new JarBuilder()
                .manifest("Main-Class: org.springframework.boot.loader.launch.JarLauncher",
                        "Start-Class: fixtures.web.DemoApplication",
                        "Class-Path: lib/helper-3.1.jar")
                .add("org/springframework/boot/loader/launch/JarLauncher.class",
                        syntheticClass("org/springframework/boot/loader/launch/JarLauncher", "LAUNCHER"))
                .add("META-INF/maven/dev.nexus.fixture/demo-app/pom.properties",
                        "groupId=dev.nexus.fixture\nartifactId=demo-app\nversion=1.0.0\n")
                .fixtureClass(BOOT_CLASSES, SHAPE)
                .fixtureClass(BOOT_CLASSES, CIRCLE)
                .fixtureClass(BOOT_CLASSES, REGISTRY)
                .fixtureClass(BOOT_CLASSES, CALL_KINDS)
                .fixtureClass(BOOT_CLASSES, ORDER_CONTROLLER)
                .fixtureClass(BOOT_CLASSES, ROOT_CONTROLLER)
                .fixtureClass(BOOT_CLASSES, CONFLICT_CONTROLLER)
                .fixtureClass(BOOT_CLASSES, AUDITED_GET)
                .fixtureClass(BOOT_CLASSES, CONTRACT_API)
                .fixtureClass(BOOT_CLASSES, ORDER_REPOSITORY)
                .fixtureClass(BOOT_CLASSES, SIDE_EFFECT)
                .add("BOOT-INF/lib/acme-core-1.4.2.jar", libraryWithPom())
                .add("BOOT-INF/lib/plain-utils-2.0.1.jar", libraryWithoutPom("org/plain/Utils"))
                .add("BOOT-INF/lib/legacy.jar", libraryWithoutPom("org/legacy/Old"))
                .add("BOOT-INF/lib/log4j-1.2-api-2.20.0.jar", libraryWithoutPom("org/bridge/Api"));
    }

    public static Path write(Path dir, String fileName, byte[] content) {
        try {
            Files.createDirectories(dir);
            return Files.write(dir.resolve(fileName), content);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Replaces every occurrence of {@code from} with the equally long {@code to}, e.g. to forge duplicate names. */
    public static byte[] replaceAscii(byte[] data, String from, String to) {
        byte[] source = from.getBytes(StandardCharsets.ISO_8859_1);
        byte[] target = to.getBytes(StandardCharsets.ISO_8859_1);
        if (source.length != target.length) {
            throw new IllegalArgumentException("replacement must keep the length");
        }
        byte[] result = data.clone();
        for (int i = 0; i <= result.length - source.length; i++) {
            boolean match = true;
            for (int j = 0; j < source.length && match; j++) {
                match = result[i + j] == source[j];
            }
            if (match) {
                System.arraycopy(target, 0, result, i, target.length);
            }
        }
        return result;
    }

    public static AnalysisResult analyze(Path file) {
        return analyze(file, AnalysisOptions.defaults());
    }

    public static AnalysisResult analyze(Path file, AnalysisOptions options) {
        return new ArtifactAnalyzer().analyze(file, options);
    }

    public static ClassInfo classNamed(AnalysisResult result, String name) {
        return result.classes().stream().filter(c -> c.name().equals(name)).findFirst()
                .orElseThrow(() -> new AssertionError("class not in result: " + name));
    }

    public static MethodInfo method(ClassInfo info, String name, String descriptor) {
        return info.methods().stream()
                .filter(m -> m.name().equals(name) && m.descriptor().equals(descriptor)).findFirst()
                .orElseThrow(() -> new AssertionError("method not found: " + name + descriptor));
    }

    public static List<String> classNames(AnalysisResult result) {
        return result.classes().stream().map(ClassInfo::name).toList();
    }

    public static List<Diagnostic> diagnostics(AnalysisResult result, String code) {
        return result.diagnostics().stream().filter(d -> d.code().equals(code)).toList();
    }

    public static boolean hasDiagnostic(AnalysisResult result, String code) {
        return !diagnostics(result, code).isEmpty();
    }
}
