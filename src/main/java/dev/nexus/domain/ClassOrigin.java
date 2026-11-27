package dev.nexus.domain;

public enum ClassOrigin {
    /** Root classes of a plain JAR, a standalone class file, or BOOT-INF/classes of a Spring Boot JAR. */
    APPLICATION,
    /** Classes at the root of a Spring Boot executable JAR (normally the launcher). */
    CONTAINER_ROOT,
    /** Classes read from a nested library when library analysis is enabled. */
    LIBRARY
}
