package dev.nexus;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.nexus.domain.AnalysisOptions;
import dev.nexus.domain.AnalysisResult;
import dev.nexus.domain.ArtifactLayout;
import dev.nexus.domain.ClassInfo;
import dev.nexus.domain.ClassOrigin;
import dev.nexus.domain.Dependency;
import dev.nexus.testing.Fixtures;
import dev.nexus.testing.JarBuilder;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LayoutTest {

    private static final String GREETER = "mr/Greeter";

    @TempDir
    Path temp;

    @Test
    void t03_bootLayoutSeparatesApplicationLauncherAndLibraries() {
        Path jar = Fixtures.write(temp, "boot.jar", Fixtures.bootJar().build());

        AnalysisResult inventoryOnly = Fixtures.analyze(jar);
        assertEquals(ArtifactLayout.SPRING_BOOT_JAR, inventoryOnly.artifact().layout());
        assertFalse(inventoryOnly.partial(), inventoryOnly.diagnostics().toString());
        ClassInfo controller = Fixtures.classNamed(inventoryOnly, "fixtures.web.OrderController");
        assertEquals(ClassOrigin.APPLICATION, controller.origin());
        assertEquals("BOOT-INF/classes/fixtures/web/OrderController.class", controller.entry());
        assertEquals(ClassOrigin.CONTAINER_ROOT,
                Fixtures.classNamed(inventoryOnly, "org.springframework.boot.loader.launch.JarLauncher").origin());
        assertTrue(inventoryOnly.classes().stream().noneMatch(c -> c.origin() == ClassOrigin.LIBRARY));
        List<Dependency> libraries = inventoryOnly.dependencies().stream()
                .filter(d -> d.role().equals(Dependency.NESTED_LIBRARY)).toList();
        assertEquals(4, libraries.size());
        assertTrue(libraries.stream().noneMatch(Dependency::classesAnalyzed));
        assertTrue(libraries.stream().allMatch(d -> d.sha256() != null && d.sizeBytes() != null));

        AnalysisResult withLibraries = Fixtures.analyze(jar, AnalysisOptions.defaults().withIncludeLibs(true));
        ClassInfo engine = Fixtures.classNamed(withLibraries, "com.acme.core.Engine");
        assertEquals(ClassOrigin.LIBRARY, engine.origin());
        assertEquals("BOOT-INF/lib/acme-core-1.4.2.jar!/com/acme/core/Engine.class", engine.entry());
        assertTrue(withLibraries.dependencies().stream()
                .filter(d -> d.role().equals(Dependency.NESTED_LIBRARY)).allMatch(Dependency::classesAnalyzed));
        assertEquals(inventoryOnly.classes().size() + 4, withLibraries.classes().size());
    }

    @Test
    void t04_multiReleaseSelectsHighestVersionNotAboveTarget() {
        Path jar = Fixtures.write(temp, "mr.jar", multiRelease(true).build());

        assertVariant(jar, 17, "V11", 11, "META-INF/versions/11/mr/Greeter.class");
        assertVariant(jar, 21, "V21", 21, "META-INF/versions/21/mr/Greeter.class");
        assertVariant(jar, 25, "V21", 21, "META-INF/versions/21/mr/Greeter.class");
        assertVariant(jar, 8, "BASE", null, "mr/Greeter.class");

        AnalysisResult result = Fixtures.analyze(jar, AnalysisOptions.defaults().withTargetJava(17));
        assertTrue(result.artifact().multiRelease());
        assertFalse(result.partial());
        assertEquals(List.of("mr.Greeter", "mr.Only"), Fixtures.classNames(result).stream().sorted().toList());
    }

    @Test
    void t04_versionedEntriesNeverReplaceBaseWithoutManifestFlag() {
        Path jar = Fixtures.write(temp, "not-mr.jar", multiRelease(false).build());
        AnalysisResult result = Fixtures.analyze(jar, AnalysisOptions.defaults().withTargetJava(21));

        assertFalse(result.artifact().multiRelease());
        ClassInfo greeter = Fixtures.classNamed(result, "mr.Greeter");
        assertEquals("BASE", greeter.fields().get(0).name());
        assertNull(greeter.release());
        assertEquals(1, result.classes().stream().filter(c -> c.name().equals("mr.Greeter")).count());
        assertTrue(Fixtures.hasDiagnostic(result, "VERSIONED_ENTRIES_IGNORED"));
        assertFalse(result.partial());
    }

    private static void assertVariant(Path jar, int targetJava, String expectedField, Integer expectedRelease,
            String expectedEntry) {
        AnalysisResult result = Fixtures.analyze(jar, AnalysisOptions.defaults().withTargetJava(targetJava));
        assertEquals(1, result.classes().stream().filter(c -> c.name().equals("mr.Greeter")).count());
        ClassInfo greeter = Fixtures.classNamed(result, "mr.Greeter");
        assertEquals(expectedField, greeter.fields().get(0).name(), "target " + targetJava);
        assertEquals(expectedRelease, greeter.release());
        assertEquals(expectedEntry, greeter.entry());
    }

    private static JarBuilder multiRelease(boolean flagged) {
        JarBuilder builder = new JarBuilder();
        if (flagged) {
            builder.manifest("Multi-Release: true");
        } else {
            builder.manifest();
        }
        return builder
                .add("mr/Greeter.class", Fixtures.syntheticClass(GREETER, "BASE"))
                .add("mr/Only.class", Fixtures.syntheticClass("mr/Only", "ONLY"))
                .add("META-INF/versions/11/mr/Greeter.class", Fixtures.syntheticClass(GREETER, "V11"))
                .add("META-INF/versions/21/mr/Greeter.class", Fixtures.syntheticClass(GREETER, "V21"));
    }
}
