package dev.nexus.domain;

public record GraphNode(String id, String kind, String label, String className, String entry) {

    public static final String METHOD = "METHOD";
    public static final String EXTERNAL_METHOD = "EXTERNAL_METHOD";
    public static final String UNRESOLVED_METHOD = "UNRESOLVED_METHOD";
    public static final String DYNAMIC_SITE = "DYNAMIC_SITE";
}
