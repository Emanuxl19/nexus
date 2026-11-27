package dev.nexus.domain;

/** Result of matching a symbolic call target against the classes read from the artifact. Never a runtime target. */
public enum Resolution {
    DECLARED_IN_ARTIFACT,
    /** The owner does not declare the method; a supertype read from the artifact does, and the owner inherits it. */
    DECLARED_ON_SUPERTYPE,
    EXTERNAL,
    AMBIGUOUS_OWNER,
    /** A supertype is defined more than once, or unrelated superinterfaces declare the method. */
    AMBIGUOUS_SUPERTYPE,
    /** Declared neither by the owner nor by a supertype that the artifact alone lets the search reach. */
    NOT_DECLARED_ON_OWNER,
    NOT_APPLICABLE
}
