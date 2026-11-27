package dev.nexus.domain;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public record FieldInfo(
        String name,
        String descriptor,
        String signature,
        int accessFlags,
        List<String> modifiers,
        List<AnnotationInfo> annotations) {

    /** Copies every collection so that the record cannot be changed through the caller's reference. */
    public FieldInfo {
        modifiers = Collections.unmodifiableList(new ArrayList<>(modifiers));
        annotations = Collections.unmodifiableList(new ArrayList<>(annotations));
    }
}
