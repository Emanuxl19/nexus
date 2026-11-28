package dev.nexus.decompile;

/** Outcome for one requested class: {@code source} is null when it could not be decompiled. */
public record DecompiledClass(String className, String entry, String source) {
}
