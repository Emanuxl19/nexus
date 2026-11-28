package dev.nexus.domain;

/** A declared endpoint present in only one of the artifacts; {@code change} is ADDED or REMOVED. */
public record EndpointChange(String change, String httpMethod, String path, String handler) {
}
