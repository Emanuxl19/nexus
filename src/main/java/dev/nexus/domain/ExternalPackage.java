package dev.nexus.domain;

/** A package referenced by analyzed classes but not defined by any of them. */
public record ExternalPackage(String name, int referencingClasses, boolean jdk) {
}
