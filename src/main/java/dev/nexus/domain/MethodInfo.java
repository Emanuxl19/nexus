package dev.nexus.domain;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** {@code firstLine} is null when the class file carries no line number table for the method. */
public record MethodInfo(
        String name,
        String descriptor,
        String signature,
        int accessFlags,
        List<String> modifiers,
        List<String> exceptions,
        List<AnnotationInfo> annotations,
        boolean hasCode,
        int instructionCount,
        Integer firstLine) {

    /** Copies every collection so that the record cannot be changed through the caller's reference. */
    public MethodInfo {
        modifiers = Collections.unmodifiableList(new ArrayList<>(modifiers));
        exceptions = Collections.unmodifiableList(new ArrayList<>(exceptions));
        annotations = Collections.unmodifiableList(new ArrayList<>(annotations));
    }
}
