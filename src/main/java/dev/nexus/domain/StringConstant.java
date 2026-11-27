package dev.nexus.domain;

public record StringConstant(MethodId method, int instructionOrdinal, Integer sourceLine, String value) {
}
