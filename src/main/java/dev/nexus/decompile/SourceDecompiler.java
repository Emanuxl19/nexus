package dev.nexus.decompile;

import java.util.Map;

/**
 * Reconstructs Java-like text from class files. Implementations read the bytes as data: they must not define,
 * load or run the classes they are given.
 */
public interface SourceDecompiler {

    /** Name and version of the decompiler, for the header of what it produces. */
    String description();

    /**
     * Decompiles one top-level class together with its nested classes.
     *
     * @param classFiles class file bytes by internal name without the extension, such as {@code app/Orders} and
     *                   {@code app/Orders$Item}
     * @return source text by qualified class name; empty when the decompiler produced nothing
     */
    Map<String, String> decompile(Map<String, byte[]> classFiles);
}
