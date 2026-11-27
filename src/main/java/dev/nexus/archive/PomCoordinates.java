package dev.nexus.archive;

/** Coordinates declared by a META-INF/maven pom.properties entry. Members are null when the property is absent. */
public record PomCoordinates(String entry, String groupId, String artifactId, String version) {

    public boolean complete() {
        return groupId != null && artifactId != null && version != null;
    }
}
