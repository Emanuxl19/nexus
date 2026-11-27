package dev.nexus.domain;

/**
 * A dependency indication. Coordinates are OBSERVED only when declared in a pom.properties, INFERRED when derived
 * from a file name, and UNKNOWN (null members) otherwise.
 */
public record Dependency(
        String role,
        String name,
        String entry,
        String groupId,
        String artifactId,
        String version,
        EvidenceStatus coordinatesStatus,
        String coordinatesSource,
        String sha256,
        Long sizeBytes,
        boolean classesAnalyzed) {

    public static final String NESTED_LIBRARY = "NESTED_LIBRARY";
    public static final String EMBEDDED_COORDINATES = "EMBEDDED_COORDINATES";
    public static final String MANIFEST_CLASS_PATH = "MANIFEST_CLASS_PATH";
}
