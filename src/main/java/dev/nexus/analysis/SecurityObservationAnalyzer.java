package dev.nexus.analysis;

import dev.nexus.domain.Evidence;
import dev.nexus.domain.EvidenceStatus;
import dev.nexus.domain.Finding;
import dev.nexus.domain.MethodId;
import dev.nexus.domain.SecurityObservation;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Turns bytecode observations into inferred candidates. A candidate says the pattern exists; it never says the
 * code is exploitable, and a hard-coded secret's text is not part of the finding.
 */
public final class SecurityObservationAnalyzer {

    private static final Map<String, String> KINDS = Map.of(
            "WEAK_CRYPTO", Finding.WEAK_CRYPTO_CANDIDATE,
            "WEAK_RANDOM", Finding.WEAK_RANDOM_CANDIDATE,
            "HARDCODED_SECRET", Finding.HARDCODED_SECRET_CANDIDATE,
            "INSECURE_COOKIE", Finding.INSECURE_COOKIE_CANDIDATE);

    private static final Map<String, List<String>> LIMITATIONS = Map.of(
            Finding.WEAK_CRYPTO_CANDIDATE, List.of(
                    "Only a constant algorithm is seen; an algorithm read from configuration or computed is not",
                    "What the algorithm protects (password, integrity, cache key) is not known"),
            Finding.WEAK_RANDOM_CANDIDATE, List.of(
                    "Whether the value protects anything is not known; code that only draws a number is a false positive"),
            Finding.HARDCODED_SECRET_CANDIDATE, List.of(
                    "A constant read from a file or an environment variable is not seen",
                    "The value is never written to the report; only its length is"),
            Finding.INSECURE_COOKIE_CANDIDATE, List.of(
                    "A cookie that never calls setSecure is not reported; the transport (HTTPS) is not known"));

    public List<Finding> analyze(List<SecurityObservation> observations, FindingFactory factory) {
        List<Finding> findings = new ArrayList<>();
        for (SecurityObservation observation : observations) {
            String kind = KINDS.get(observation.kind());
            MethodId method = observation.method();
            Map<String, Object> value = new LinkedHashMap<>();
            value.put("api", observation.detail());
            if (observation.constantLength() >= 0) {
                value.put("constantLength", observation.constantLength());
                value.put("valueRedacted", true);
            }
            String subject = method.display() + "@" + observation.instructionOrdinal();
            Evidence evidence = new Evidence(method.entry(), method.className(), method.name(), method.descriptor(),
                    observation.sourceLine(), observation.instructionOrdinal(), Evidence.CLASSFILE_INSTRUCTION);
            findings.add(factory.create(kind, EvidenceStatus.INFERRED, subject, value, evidence,
                    LIMITATIONS.get(kind)));
        }
        return findings;
    }
}
