package dev.nexus;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.nexus.domain.AnalysisResult;
import dev.nexus.domain.EvidenceStatus;
import dev.nexus.domain.Finding;
import dev.nexus.export.JsonExporter;
import dev.nexus.export.MarkdownExporter;
import dev.nexus.testing.Fixtures;
import dev.nexus.testing.JarBuilder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The four security candidates reach the report as inferred findings, and no secret text does. */
class SecurityFindingsTest {

    @TempDir
    static Path temp;

    private static AnalysisResult result;

    @BeforeAll
    static void analyze() throws Exception {
        result = Fixtures.analyze(Fixtures.write(temp, "weak.jar",
                new JarBuilder().manifest().fixtureClass("", "fixtures/security/WeakSpots").build()));
    }

    private static List<Finding> of(String kind) {
        return result.findings().stream().filter(f -> f.kind().equals(kind)).toList();
    }

    @Test
    void eachPatternIsReportedOnceAndTheSafeVariantsAreNot() {
        assertEquals(1, of(Finding.WEAK_CRYPTO_CANDIDATE).stream()
                .filter(f -> f.subject().contains("weakCipher")).count());
        assertEquals(2, of(Finding.WEAK_CRYPTO_CANDIDATE).size());
        assertEquals(1, of(Finding.WEAK_RANDOM_CANDIDATE).size());
        assertEquals(2, of(Finding.HARDCODED_SECRET_CANDIDATE).size());
        assertEquals(0, of(Finding.INSECURE_COOKIE_CANDIDATE).size());
    }

    @Test
    void theyAreInferredAndCarryLimitationsAndEvidence() {
        Finding finding = of(Finding.WEAK_CRYPTO_CANDIDATE).get(0);
        assertEquals(EvidenceStatus.INFERRED, finding.status());
        assertFalse(finding.value().containsKey("constantLength"));
        assertFalse(finding.value().containsKey("valueRedacted"));
        assertTrue(finding.limitations().size() >= 2);
        assertEquals(1, finding.evidence().size());
        assertTrue(finding.evidence().get(0).sourceLine() != null);
    }

    @Test
    void theSecretValueIsNotInAnyReportOrFinding() {
        assertEquals("fixture-secret-9f3a".length(),
                of(Finding.HARDCODED_SECRET_CANDIDATE).get(0).value().get("constantLength"));
        String json = new String(new JsonExporter().export(result), StandardCharsets.UTF_8);
        String markdown = new String(new MarkdownExporter().export(result), StandardCharsets.UTF_8);
        for (String report : List.of(json, markdown, result.findings().toString(),
                result.diagnostics().toString())) {
            assertFalse(report.contains("fixture-secret-9f3a"));
        }
        assertTrue(markdown.contains("value redacted"));
    }
}
