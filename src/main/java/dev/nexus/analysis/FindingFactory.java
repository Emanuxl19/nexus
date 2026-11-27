package dev.nexus.analysis;

import dev.nexus.domain.Evidence;
import dev.nexus.domain.EvidenceStatus;
import dev.nexus.domain.Finding;
import dev.nexus.infrastructure.Hashing;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Creates findings with deterministic identifiers. The id is the first 32 hex digits of
 * SHA-256(artifactSha256 LF kind LF subject LF canonical(value)), where canonical() renders maps with sorted keys.
 * It therefore depends on what was found and where, not on scan order.
 */
public final class FindingFactory {

    private final String artifactSha256;

    public FindingFactory(String artifactSha256) {
        this.artifactSha256 = artifactSha256;
    }

    public Finding create(String kind, EvidenceStatus status, String subject, Map<String, Object> value,
            Evidence evidence, List<String> limitations) {
        if (evidence == null || evidence.entry() == null) {
            throw new IllegalStateException("a finding requires evidence with an archive entry: " + kind);
        }
        Map<String, Object> sorted = Collections.unmodifiableMap(new TreeMap<>(value));
        String canonical = artifactSha256 + "\n" + kind + "\n" + subject + "\n" + canonical(sorted);
        String id = Hashing.sha256Hex(canonical).substring(0, 32);
        return new Finding(id, kind, status, subject, sorted, List.of(evidence), List.copyOf(limitations));
    }

    static String canonical(Object value) {
        StringBuilder out = new StringBuilder();
        append(out, value);
        return out.toString();
    }

    private static void append(StringBuilder out, Object value) {
        if (value instanceof Map<?, ?> map) {
            out.append('{');
            Map<String, Object> sorted = new TreeMap<>();
            map.forEach((key, item) -> sorted.put(String.valueOf(key), item));
            sorted.forEach((key, item) -> {
                out.append(key).append('=');
                append(out, item);
                out.append(';');
            });
            out.append('}');
        } else if (value instanceof List<?> list) {
            out.append('[');
            for (Object item : list) {
                append(out, item);
                out.append(',');
            }
            out.append(']');
        } else if (value instanceof String text) {
            out.append('"').append(text.replace("\\", "\\\\").replace("\"", "\\\"")).append('"');
        } else {
            out.append(value);
        }
    }
}
