package dev.nexus.domain;

public enum CallKind {
    /** invokestatic or invokespecial: the symbolic target is selected without virtual dispatch. */
    DIRECT_REFERENCE,
    VIRTUAL_REFERENCE,
    INTERFACE_REFERENCE,
    /** invokedynamic: the target is linked at run time by a bootstrap method. */
    DYNAMIC_SITE,
    /** The owner is in the artifact but the symbolic target could not be matched to one declared method. */
    UNRESOLVED
}
