package dev.nexus.domain;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * {@code firstLine} is null when the class file carries no line number table for the method.
 * {@code annotationDefault} is the default value of an annotation attribute, in the same representation as the
 * values of {@link AnnotationInfo}, and null for every other method. Like those values, it is not exported.
 */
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
        Integer firstLine,
        Object annotationDefault) {

    /** Copies every collection so that the record cannot be changed through the caller's reference. */
    public MethodInfo {
        modifiers = Collections.unmodifiableList(new ArrayList<>(modifiers));
        exceptions = Collections.unmodifiableList(new ArrayList<>(exceptions));
        annotations = Collections.unmodifiableList(new ArrayList<>(annotations));
        annotationDefault = Snapshots.copyOfValue(annotationDefault);
    }

    /** A method that is not an annotation attribute with a default. */
    public MethodInfo(String name, String descriptor, String signature, int accessFlags, List<String> modifiers,
            List<String> exceptions, List<AnnotationInfo> annotations, boolean hasCode, int instructionCount,
            Integer firstLine) {
        this(name, descriptor, signature, accessFlags, modifiers, exceptions, annotations, hasCode,
                instructionCount, firstLine, null);
    }
}
