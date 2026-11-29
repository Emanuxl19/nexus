package dev.nexus.domain;

/**
 * A bytecode pattern that may weaken security. {@code detail} names the API or the algorithm and never holds a secret;
 * {@code constantLength} is the length of a hard-coded value (-1 when the pattern has none).
 */
public record SecurityObservation(MethodId method, int instructionOrdinal, Integer sourceLine, String kind,
        String detail, int constantLength) {
}
