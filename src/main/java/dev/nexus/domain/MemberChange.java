package dev.nexus.domain;

/**
 * One difference inside a class present in both artifacts. {@code signature} identifies the member (name and
 * descriptor) and is null for class-level aspects; {@code detail} states the old and the new value of a change.
 */
public record MemberChange(String change, String member, String signature, String detail) {

    public static final String ADDED = "ADDED";
    public static final String REMOVED = "REMOVED";
    public static final String CHANGED = "CHANGED";

    public static final String METHOD = "METHOD";
    public static final String FIELD = "FIELD";
    public static final String INTERFACE = "INTERFACE";
    public static final String SUPERCLASS = "SUPERCLASS";
    public static final String CLASS_MODIFIERS = "CLASS_MODIFIERS";
    public static final String CLASS_FILE_VERSION = "CLASS_FILE_VERSION";
}
