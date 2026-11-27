package dev.nexus.domain;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Copies of loosely typed value maps that do not share any nested list or map with the original. */
final class Snapshots {

    private Snapshots() {
    }

    /**
     * Keeps iteration order and null values; every nested list or map becomes a read-only copy. The top-level map is
     * returned modifiable so that the caller wraps it itself, where static analysis can see the wrapping.
     */
    static Map<String, Object> copyOfValues(Map<String, Object> values) {
        Map<String, Object> copy = new LinkedHashMap<>();
        values.forEach((key, value) -> copy.put(key, copyOfValue(value)));
        return copy;
    }

    /** A nested list or map becomes a read-only copy; any other value is immutable and returned as is. */
    static Object copyOfValue(Object value) {
        if (value instanceof List<?> list) {
            List<Object> copy = new ArrayList<>(list.size());
            for (Object element : list) {
                copy.add(copyOfValue(element));
            }
            return Collections.unmodifiableList(copy);
        }
        if (value instanceof Map<?, ?> map) {
            Map<Object, Object> copy = new LinkedHashMap<>();
            map.forEach((key, element) -> copy.put(key, copyOfValue(element)));
            return Collections.unmodifiableMap(copy);
        }
        return value;
    }
}
