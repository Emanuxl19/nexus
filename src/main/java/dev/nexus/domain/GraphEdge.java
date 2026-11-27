package dev.nexus.domain;

public record GraphEdge(
        String id,
        String source,
        String target,
        CallKind kind,
        Resolution resolution,
        String opcode,
        int instructionOrdinal,
        Integer sourceLine) {
}
