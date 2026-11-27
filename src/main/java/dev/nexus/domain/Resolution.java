package dev.nexus.domain;

/** Result of matching a symbolic call target against the classes read from the artifact. Never a runtime target. */
public enum Resolution {
    DECLARED_IN_ARTIFACT,
    EXTERNAL,
    AMBIGUOUS_OWNER,
    NOT_DECLARED_ON_OWNER,
    NOT_APPLICABLE
}
