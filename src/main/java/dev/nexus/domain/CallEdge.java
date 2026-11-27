package dev.nexus.domain;

/** {@code targetEntry} is set only when the symbolic target is declared by exactly one class of the artifact. */
public record CallEdge(CallSite site, CallKind kind, Resolution resolution, String targetEntry) {
}
