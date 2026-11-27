package dev.nexus;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import dev.nexus.domain.AnalysisResult;
import dev.nexus.domain.Dependency;
import dev.nexus.domain.EvidenceStatus;
import dev.nexus.infrastructure.Hashing;
import dev.nexus.testing.Fixtures;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DependencyTest {

    @TempDir
    Path temp;

    @Test
    void t12_coordinatesAreObservedInferredOrUnknownAccordingToTheirSource() {
        AnalysisResult result = Fixtures.analyze(Fixtures.write(temp, "boot.jar", Fixtures.bootJar().build()));

        Dependency declared = named(result, "acme-core-1.4.2.jar");
        assertEquals(Dependency.NESTED_LIBRARY, declared.role());
        assertEquals("BOOT-INF/lib/acme-core-1.4.2.jar", declared.entry());
        assertEquals("com.acme", declared.groupId());
        assertEquals("acme-core", declared.artifactId());
        assertEquals("1.4.2", declared.version());
        assertEquals(EvidenceStatus.OBSERVED, declared.coordinatesStatus());
        assertEquals("POM_PROPERTIES", declared.coordinatesSource());
        assertEquals(Hashing.sha256Hex(Fixtures.libraryWithPom()), declared.sha256());

        Dependency inferred = named(result, "plain-utils-2.0.1.jar");
        assertNull(inferred.groupId());
        assertEquals("plain-utils", inferred.artifactId());
        assertEquals("2.0.1", inferred.version());
        assertEquals(EvidenceStatus.INFERRED, inferred.coordinatesStatus());
        assertEquals("FILE_NAME", inferred.coordinatesSource());

        for (String ambiguous : new String[] {"legacy.jar", "log4j-1.2-api-2.20.0.jar"}) {
            Dependency unknown = named(result, ambiguous);
            assertEquals(EvidenceStatus.UNKNOWN, unknown.coordinatesStatus(), ambiguous);
            assertNull(unknown.groupId());
            assertNull(unknown.artifactId());
            assertNull(unknown.version());
            assertNotNull(unknown.sha256());
        }

        Dependency embedded = result.dependencies().stream()
                .filter(d -> d.role().equals(Dependency.EMBEDDED_COORDINATES)).findFirst().orElseThrow();
        assertEquals("dev.nexus.fixture", embedded.groupId());
        assertEquals("demo-app", embedded.artifactId());
        assertEquals("1.0.0", embedded.version());
        assertEquals(EvidenceStatus.OBSERVED, embedded.coordinatesStatus());
        assertEquals("META-INF/maven/dev.nexus.fixture/demo-app/pom.properties", embedded.entry());

        Dependency classPath = result.dependencies().stream()
                .filter(d -> d.role().equals(Dependency.MANIFEST_CLASS_PATH)).findFirst().orElseThrow();
        assertEquals("lib/helper-3.1.jar", classPath.name());
        assertEquals("helper", classPath.artifactId());
        assertEquals("3.1", classPath.version());
        assertEquals(EvidenceStatus.INFERRED, classPath.coordinatesStatus());
        assertNull(classPath.sha256());

        assertEquals(6, result.dependencies().size());
    }

    private static Dependency named(AnalysisResult result, String name) {
        return result.dependencies().stream().filter(d -> name.equals(d.name())).findFirst()
                .orElseThrow(() -> new AssertionError("dependency not found: " + name));
    }
}
