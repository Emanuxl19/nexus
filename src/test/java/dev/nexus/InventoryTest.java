package dev.nexus;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.nexus.domain.AnalysisResult;
import dev.nexus.domain.ArtifactLayout;
import dev.nexus.domain.CallEdge;
import dev.nexus.domain.ClassInfo;
import dev.nexus.domain.ClassOrigin;
import dev.nexus.domain.FieldInfo;
import dev.nexus.domain.MethodInfo;
import dev.nexus.export.JsonExporter;
import dev.nexus.infrastructure.Hashing;
import dev.nexus.testing.Fixtures;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class InventoryTest {

    @TempDir
    Path temp;

    @Test
    void t01_simpleJarInventoryMatchesFixture() {
        byte[] jar = Fixtures.simpleJar().build();
        AnalysisResult result = Fixtures.analyze(Fixtures.write(temp, "simple.jar", jar));

        assertFalse(result.partial());
        assertTrue(result.diagnostics().isEmpty(), result.diagnostics().toString());
        assertEquals("simple.jar", result.artifact().fileName());
        assertEquals(Hashing.sha256Hex(jar), result.artifact().sha256());
        assertEquals(jar.length, result.artifact().sizeBytes());
        assertEquals(ArtifactLayout.PLAIN_JAR, result.artifact().layout());
        assertEquals("nexus-tests", result.artifact().manifest().get("Created-By"));
        assertEquals(List.of("fixtures.simple.Circle", "fixtures.simple.Shape", "fixtures.simple.ShapeRegistry"),
                Fixtures.classNames(result));

        ClassInfo circle = Fixtures.classNamed(result, "fixtures.simple.Circle");
        assertEquals("fixtures/simple/Circle.class", circle.entry());
        assertEquals(ClassOrigin.APPLICATION, circle.origin());
        assertNull(circle.release());
        assertEquals(65, circle.majorVersion());
        assertEquals("java.lang.Object", circle.superName());
        assertEquals(List.of("fixtures.simple.Shape", "java.lang.Comparable"), circle.interfaces());
        assertNotNull(circle.signature());
        assertEquals("Circle.java", circle.sourceFile());
        assertEquals(List.of("public"), circle.modifiers());

        FieldInfo radius = circle.fields().stream().filter(f -> f.name().equals("radius")).findFirst().orElseThrow();
        assertEquals("D", radius.descriptor());
        assertEquals(List.of("private", "final"), radius.modifiers());
        FieldInfo revision = circle.fields().stream().filter(f -> f.name().equals("revision")).findFirst()
                .orElseThrow();
        assertEquals(List.of("protected", "volatile"), revision.modifiers());

        List<String> scaleDescriptors = circle.methods().stream().filter(m -> m.name().equals("scale"))
                .map(MethodInfo::descriptor).sorted().toList();
        assertEquals(List.of("(D)Lfixtures/simple/Circle;", "(DD)Lfixtures/simple/Circle;",
                "(I)Lfixtures/simple/Circle;"), scaleDescriptors);
        assertEquals(List.of("java.lang.IllegalStateException"),
                Fixtures.method(circle, "validate", "()V").exceptions());
        MethodInfo bridge = Fixtures.method(circle, "compareTo", "(Ljava/lang/Object;)I");
        assertTrue(bridge.modifiers().containsAll(List.of("bridge", "synthetic")));
        MethodInfo area = Fixtures.method(circle, "area", "()D");
        assertTrue(area.hasCode());
        assertTrue(area.instructionCount() > 0);
        assertNotNull(area.firstLine());

        ClassInfo shape = Fixtures.classNamed(result, "fixtures.simple.Shape");
        assertTrue(shape.modifiers().containsAll(List.of("interface", "abstract")));
        assertFalse(Fixtures.method(shape, "area", "()D").hasCode());

        ClassInfo registry = Fixtures.classNamed(result, "fixtures.simple.ShapeRegistry");
        FieldInfo shapes = registry.fields().get(0);
        assertEquals("Ljava/util/List;", shapes.descriptor());
        assertEquals("Ljava/util/List<Lfixtures/simple/Shape;>;", shapes.signature());
        assertTrue(registry.referencedTypes().contains("fixtures.simple.Shape"));
        assertTrue(registry.referencedTypes().contains("java.util.ArrayList"));
    }

    @Test
    void t02_standaloneClassFileHasNoManifest() {
        Path file = Fixtures.write(temp, "Circle.class", Fixtures.classBytes(Fixtures.CIRCLE));
        AnalysisResult result = Fixtures.analyze(file);

        assertFalse(result.partial());
        assertEquals(ArtifactLayout.CLASS_FILE, result.artifact().layout());
        assertNull(result.artifact().manifest());
        assertFalse(result.artifact().multiRelease());
        assertEquals(List.of("fixtures.simple.Circle"), Fixtures.classNames(result));
        assertEquals("Circle.class", result.classes().get(0).entry());
        assertTrue(result.dependencies().isEmpty());

        String json = new String(new JsonExporter().export(result), StandardCharsets.UTF_8);
        assertTrue(json.contains("\"manifest\" : null"), json);
    }

    @Test
    void t09_classWithoutDebugInfoReportsNoLines() {
        byte[] original = Fixtures.classBytes(Fixtures.CALL_KINDS);
        AnalysisResult withDebug = Fixtures.analyze(Fixtures.write(temp.resolve("debug"), "CallKinds.class",
                original));
        AnalysisResult stripped = Fixtures.analyze(Fixtures.write(temp.resolve("stripped"), "CallKinds.class",
                Fixtures.withoutDebugInfo(original)));

        ClassInfo info = stripped.classes().get(0);
        assertNull(info.sourceFile());
        assertFalse(info.methods().isEmpty());
        for (MethodInfo method : info.methods()) {
            assertNull(method.firstLine(), method.name());
        }
        assertFalse(stripped.callEdges().isEmpty());
        for (CallEdge edge : stripped.callEdges()) {
            assertNull(edge.site().sourceLine());
        }

        assertTrue(withDebug.callEdges().stream().allMatch(e -> e.site().sourceLine() != null));
        assertEquals(withDebug.callEdges().stream().map(e -> e.site().instructionOrdinal()).toList(),
                stripped.callEdges().stream().map(e -> e.site().instructionOrdinal()).toList());
    }
}
