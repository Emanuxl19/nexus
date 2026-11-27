package dev.nexus.domain;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** {@code release} is the multi-release version the class was selected from, or null for the base entry. */
public record ClassInfo(
        String entry,
        ClassOrigin origin,
        Integer release,
        String name,
        int majorVersion,
        int minorVersion,
        int accessFlags,
        List<String> modifiers,
        String superName,
        List<String> interfaces,
        String signature,
        String sourceFile,
        List<AnnotationInfo> annotations,
        List<FieldInfo> fields,
        List<MethodInfo> methods,
        List<String> referencedTypes) {

    /** Copies every collection so that the record cannot be changed through the caller's reference. */
    public ClassInfo {
        modifiers = Collections.unmodifiableList(new ArrayList<>(modifiers));
        interfaces = Collections.unmodifiableList(new ArrayList<>(interfaces));
        annotations = Collections.unmodifiableList(new ArrayList<>(annotations));
        fields = Collections.unmodifiableList(new ArrayList<>(fields));
        methods = Collections.unmodifiableList(new ArrayList<>(methods));
        referencedTypes = Collections.unmodifiableList(new ArrayList<>(referencedTypes));
    }


    public ClassInfo withOrigin(ClassOrigin value) {
        return new ClassInfo(entry, value, release, name, majorVersion, minorVersion, accessFlags, modifiers,
                superName, interfaces, signature, sourceFile, annotations, fields, methods, referencedTypes);
    }

    public boolean declares(String methodName, String descriptor) {
        for (MethodInfo method : methods) {
            if (method.name().equals(methodName) && method.descriptor().equals(descriptor)) {
                return true;
            }
        }
        return false;
    }
}
