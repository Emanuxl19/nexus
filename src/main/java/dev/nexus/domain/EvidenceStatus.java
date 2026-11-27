package dev.nexus.domain;

/** How a reported fact was obtained. VERIFIED is reserved for independent confirmation and is never produced by v0.1. */
public enum EvidenceStatus {
    OBSERVED,
    INFERRED,
    VERIFIED,
    UNKNOWN
}
