package dev.nexus.application;

/** The input cannot produce a usable result: missing, unreadable, not a supported format, or over the size limit. */
public final class InputRejectedException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public InputRejectedException(String message) {
        super(message);
    }
}
