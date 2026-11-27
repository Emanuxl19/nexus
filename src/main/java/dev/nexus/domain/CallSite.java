package dev.nexus.domain;

/**
 * A method invocation instruction. {@code owner} is the symbolic owner and is null for invokedynamic;
 * {@code instructionOrdinal} is the zero-based index of the instruction within the method.
 */
public record CallSite(
        MethodId caller,
        int instructionOrdinal,
        Integer sourceLine,
        String opcode,
        String owner,
        String name,
        String descriptor,
        Bootstrap bootstrap) {
}
