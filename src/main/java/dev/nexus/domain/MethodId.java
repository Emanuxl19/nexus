package dev.nexus.domain;

/** Identity of a declared method: where it was read from plus class, name and descriptor. */
public record MethodId(String entry, String className, String name, String descriptor) {

    public String display() {
        return className + "#" + name + descriptor;
    }
}
