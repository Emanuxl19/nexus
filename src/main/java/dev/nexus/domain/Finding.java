package dev.nexus.domain;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

public record Finding(
        String id,
        String kind,
        EvidenceStatus status,
        String subject,
        Map<String, Object> value,
        List<Evidence> evidence,
        List<String> limitations) {

    /** Copies every collection so that the record cannot be changed through the caller's reference. */
    public Finding {
        value = Collections.unmodifiableMap(Snapshots.copyOfValues(value));
        evidence = Collections.unmodifiableList(new ArrayList<>(evidence));
        limitations = Collections.unmodifiableList(new ArrayList<>(limitations));
    }

    public static final String DECLARED_ENDPOINT = "DECLARED_ENDPOINT";
    public static final String JDBC_CALL = "JDBC_CALL";
    public static final String JPA_CALL = "JPA_CALL";
    public static final String SQL_STRING = "SQL_STRING";
    public static final String QUERY_ANNOTATION = "QUERY_ANNOTATION";
    public static final String TRANSACTIONAL_ANNOTATION = "TRANSACTIONAL_ANNOTATION";
    public static final String SQL_INJECTION_CANDIDATE = "SQL_INJECTION_CANDIDATE";
    public static final String PATH_TRAVERSAL_CANDIDATE = "PATH_TRAVERSAL_CANDIDATE";
    public static final String SSRF_CANDIDATE = "SSRF_CANDIDATE";
    public static final String COMMAND_INJECTION_CANDIDATE = "COMMAND_INJECTION_CANDIDATE";
    public static final String WEAK_CRYPTO_CANDIDATE = "WEAK_CRYPTO_CANDIDATE";
    public static final String WEAK_RANDOM_CANDIDATE = "WEAK_RANDOM_CANDIDATE";
    public static final String HARDCODED_SECRET_CANDIDATE = "HARDCODED_SECRET_CANDIDATE";
    public static final String INSECURE_COOKIE_CANDIDATE = "INSECURE_COOKIE_CANDIDATE";
}
