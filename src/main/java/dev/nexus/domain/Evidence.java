package dev.nexus.domain;

/** Optional members are null when the class file does not provide them; they are never defaulted to zero. */
public record Evidence(
        String entry,
        String className,
        String methodName,
        String descriptor,
        Integer sourceLine,
        Integer instructionOrdinal,
        String source) {

    public static final String CLASSFILE_ANNOTATION = "CLASSFILE_ANNOTATION";
    public static final String CLASSFILE_INSTRUCTION = "CLASSFILE_INSTRUCTION";
    public static final String CLASSFILE_CONSTANT = "CLASSFILE_CONSTANT";
}
