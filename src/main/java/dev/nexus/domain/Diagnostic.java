package dev.nexus.domain;

public record Diagnostic(String code, Severity severity, String message, String entry) {

    public static Diagnostic info(String code, String message, String entry) {
        return new Diagnostic(code, Severity.INFO, message, entry);
    }

    public static Diagnostic warning(String code, String message, String entry) {
        return new Diagnostic(code, Severity.WARNING, message, entry);
    }

    public static Diagnostic error(String code, String message, String entry) {
        return new Diagnostic(code, Severity.ERROR, message, entry);
    }
}
