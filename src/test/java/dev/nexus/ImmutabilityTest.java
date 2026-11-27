package dev.nexus;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.nexus.archive.ClassEntry;
import dev.nexus.archive.LayoutResolver.EntryKind;
import dev.nexus.domain.AnalysisResult;
import dev.nexus.domain.Bootstrap;
import dev.nexus.testing.Fixtures;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Records keep their own copy of collections and arrays, so a result cannot change after it is built. */
class ImmutabilityTest {

    @TempDir
    Path temp;

    @Test
    void recordIgnoresLaterChangesToTheListItWasBuiltFrom() {
        List<String> handles = new ArrayList<>(List.of("a"));
        Bootstrap bootstrap = new Bootstrap("Owner", "name", "()V", handles);

        handles.add("b");

        assertEquals(List.of("a"), bootstrap.methodHandles());
        assertThrows(UnsupportedOperationException.class, () -> bootstrap.methodHandles().add("c"));
    }

    @Test
    void classEntryNeverSharesItsByteArray() {
        byte[] source = {1, 2, 3};
        ClassEntry entry = new ClassEntry("A.class", "A.class", EntryKind.values()[0], null, source);

        source[0] = 9;
        entry.bytes()[1] = 9;

        assertArrayEquals(new byte[] {1, 2, 3}, entry.bytes());
    }

    @Test
    void analysisResultCollectionsAreReadOnly() {
        AnalysisResult result = Fixtures.analyze(Fixtures.write(temp, "boot.jar", Fixtures.bootJar().build()));

        assertThrows(UnsupportedOperationException.class, () -> result.classes().clear());
        assertThrows(UnsupportedOperationException.class, () -> result.findings().clear());
        assertThrows(UnsupportedOperationException.class, () -> result.diagnostics().clear());
        assertThrows(UnsupportedOperationException.class, () -> result.artifact().manifest().clear());
        assertThrows(UnsupportedOperationException.class, () -> result.classes().get(0).methods().clear());
    }
}
