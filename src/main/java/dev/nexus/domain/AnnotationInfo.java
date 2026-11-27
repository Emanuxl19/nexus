package dev.nexus.domain;

import java.util.Collections;
import java.util.Map;

/**
 * Values hold String, Boolean, Number, {@link EnumConstant}, {@link TypeName}, nested {@link AnnotationInfo} or a
 * List of those. They are kept for analysis and are not exported wholesale, because they may carry sensitive text.
 */
public record AnnotationInfo(String typeName, String descriptor, boolean runtimeVisible, Map<String, Object> values) {

    /** Copies the values, nested lists and maps included, so the record cannot change through a caller reference. */
    public AnnotationInfo {
        values = Collections.unmodifiableMap(Snapshots.copyOfValues(values));
    }
}
