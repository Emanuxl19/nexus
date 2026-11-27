package dev.nexus.infrastructure;

/** The requested output location cannot be written without violating the overwrite or symlink rules. */
public final class OutputRefusedException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public OutputRefusedException(String message) {
        super(message);
    }
}
