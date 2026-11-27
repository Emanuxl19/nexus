package dev.nexus.domain;

/**
 * {@code declaringClass} and {@code targetEntry} are set only when exactly one class of the artifact declares the
 * symbolic target: the owner itself, or the supertype the owner inherits the method from.
 */
public record CallEdge(CallSite site, CallKind kind, Resolution resolution, String declaringClass,
        String targetEntry) {
}
