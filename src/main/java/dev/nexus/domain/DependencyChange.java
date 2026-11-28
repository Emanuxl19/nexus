package dev.nexus.domain;

/**
 * A dependency indication that differs between the artifacts. {@code key} is group:artifact when both are known,
 * otherwise the artifact id or the file name. Versions are null when unknown.
 */
public record DependencyChange(String change, String role, String key, String oldVersion, String newVersion) {

    public static final String ADDED = "ADDED";
    public static final String REMOVED = "REMOVED";
    public static final String VERSION_CHANGED = "VERSION_CHANGED";
    /** Same version on both sides but a different SHA-256 of the nested library. */
    public static final String CONTENT_CHANGED = "CONTENT_CHANGED";
}
