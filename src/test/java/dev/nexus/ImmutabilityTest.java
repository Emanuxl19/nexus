package dev.nexus;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.nexus.archive.ArchiveScan;
import dev.nexus.archive.ClassEntry;
import dev.nexus.archive.LayoutResolver.EntryKind;
import dev.nexus.archive.NestedLibrary;
import dev.nexus.bytecode.ParsedClass;
import dev.nexus.domain.AnalysisResult;
import dev.nexus.domain.AnnotationInfo;
import dev.nexus.domain.ArtifactInfo;
import dev.nexus.domain.Bootstrap;
import dev.nexus.domain.CallGraph;
import dev.nexus.domain.ClassInfo;
import dev.nexus.domain.FieldInfo;
import dev.nexus.domain.Finding;
import dev.nexus.domain.MethodInfo;
import dev.nexus.testing.Fixtures;
import java.nio.file.Path;
import java.lang.reflect.RecordComponent;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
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

    @Test
    void everyRecordWithACollectionIsDetachedFromItsSources() throws ReflectiveOperationException {
        assertDetached(sources -> new ArchiveScan(false, false, sortedMap(sources), list(sources), list(sources),
                set(sources), 1, 1, false, false));
        assertDetached(sources -> new NestedLibrary("lib.jar", 1L, "hash", true, list(sources), 1));
        assertDetached(sources -> new ParsedClass(null, list(sources), list(sources)));
        assertDetached(sources -> new AnalysisResult("1.0", null, null, list(sources), list(sources), list(sources),
                list(sources), list(sources), list(sources), list(sources), false));
        assertDetached(sources -> new AnnotationInfo("a.B", "La/B;", true, map(sources)));
        assertDetached(sources -> new ArtifactInfo("a.jar", "hash", 1L, null, sortedMap(sources), false));
        assertDetached(sources -> new Bootstrap("Owner", "name", "()V", list(sources)));
        assertDetached(sources -> new CallGraph(list(sources), list(sources)));
        assertDetached(sources -> new ClassInfo("A.class", null, null, "A", 61, 0, 1, list(sources), null,
                list(sources), null, null, list(sources), list(sources), list(sources), list(sources)));
        assertDetached(sources -> new FieldInfo("f", "I", null, 1, list(sources), list(sources)));
        assertDetached(sources -> new Finding("id", "KIND", null, "subject", map(sources), list(sources),
                list(sources)));
        assertDetached(sources -> new MethodInfo("m", "()V", null, 1, list(sources), list(sources), list(sources),
                true, 1, null));
    }

    @Test
    void collectionsNestedInsideValueMapsAreCopiedToo() {
        List<Object> innerList = new ArrayList<>(List.of("a"));
        Map<String, Object> innerMap = new LinkedHashMap<>(Map.of("k", "v"));
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("list", innerList);
        values.put("map", innerMap);
        values.put("nothing", null);
        AnnotationInfo annotation = new AnnotationInfo("a.B", "La/B;", true, values);
        Finding finding = new Finding("id", "KIND", null, "subject", values, List.of(), List.of());

        innerList.add("b");
        innerMap.put("k2", "v2");

        for (Map<String, Object> copy : List.of(annotation.values(), finding.value())) {
            assertEquals(List.of("a"), copy.get("list"));
            assertEquals(Map.of("k", "v"), copy.get("map"));
            assertTrue(copy.containsKey("nothing"));
            assertEquals(List.of("list", "map", "nothing"), List.copyOf(copy.keySet()));
            assertThrows(UnsupportedOperationException.class, () -> ((List<?>) copy.get("list")).clear());
            assertThrows(UnsupportedOperationException.class, () -> ((Map<?, ?>) copy.get("map")).clear());
        }
    }

    private interface RecordFactory {
        Record create(List<Object> sources);
    }

    /** Builds the record from mutable collections, empties them, and expects the record not to notice. */
    private static void assertDetached(RecordFactory factory) throws ReflectiveOperationException {
        List<Object> sources = new ArrayList<>();
        Record record = factory.create(sources);
        String name = record.getClass().getSimpleName();
        String before = record.toString();
        assertFalse(sources.isEmpty(), name);

        for (Object source : sources) {
            if (source instanceof Map<?, ?> map) {
                map.clear();
            } else {
                ((Collection<?>) source).clear();
            }
        }

        assertEquals(before, record.toString(), name);
        for (RecordComponent component : record.getClass().getRecordComponents()) {
            Object value = component.getAccessor().invoke(record);
            if (value instanceof Map<?, ?> map) {
                assertThrows(UnsupportedOperationException.class, map::clear, name + "." + component.getName());
            } else if (value instanceof Collection<?> collection) {
                assertThrows(UnsupportedOperationException.class, collection::clear,
                        name + "." + component.getName());
            }
        }
    }

    /** The element type is irrelevant here, so one marker object stands in for any of them. */
    @SuppressWarnings("unchecked")
    private static <T> List<T> list(List<Object> sources) {
        List<Object> list = new ArrayList<>(List.of("marker"));
        sources.add(list);
        return (List<T>) list;
    }

    private static Set<String> set(List<Object> sources) {
        Set<String> set = new HashSet<>(Set.of("marker"));
        sources.add(set);
        return set;
    }

    private static Map<String, Object> map(List<Object> sources) {
        Map<String, Object> map = new LinkedHashMap<>(Map.of("key", "marker"));
        sources.add(map);
        return map;
    }

    private static SortedMap<String, String> sortedMap(List<Object> sources) {
        SortedMap<String, String> map = new TreeMap<>(Map.of("key", "marker"));
        sources.add(map);
        return map;
    }
}
