package dev.nexus;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.code_intelligence.jazzer.junit.FuzzTest;
import dev.nexus.application.ArtifactAnalyzer;
import dev.nexus.application.InputRejectedException;
import dev.nexus.bytecode.ClassFileParser;
import dev.nexus.bytecode.ClassParseException;
import dev.nexus.bytecode.ParseBudget;
import dev.nexus.bytecode.ParsedClass;
import dev.nexus.domain.AnalysisLimits;
import dev.nexus.domain.AnalysisOptions;
import dev.nexus.domain.AnalysisResult;
import dev.nexus.domain.ClassOrigin;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Fuzz targets for the two readers of hostile input. Without JAZZER_FUZZ set they replay the seed inputs as plain
 * tests; with JAZZER_FUZZ=1 Jazzer mutates the seeds. The only accepted failures are the two documented exceptions.
 */
class HostileInputFuzzTest {

    private static final AnalysisOptions OPTIONS = AnalysisOptions.defaults().withIncludeLibs(true).withLimits(
            AnalysisLimits.defaults().withMaxTotalBytes(8L * 1024 * 1024).withTimeBudgetMillis(5_000));

    private final ClassFileParser parser = new ClassFileParser();
    private final ArtifactAnalyzer analyzer = new ArtifactAnalyzer();

    @FuzzTest(maxDuration = "60s")
    void classBytes(byte[] data) {
        ParseBudget budget = new ParseBudget(10_000, 10_000);
        try {
            ParsedClass parsed = parser.parse(data, "fuzz.class", ClassOrigin.APPLICATION, null, text -> true,
                    budget);
            assertNotNull(parsed.info().name());
            assertTrue(parsed.callSites().size() <= 10_000);
            assertTrue(parsed.strings().size() <= 10_000);
        } catch (ClassParseException expected) {
            assertNotNull(expected.getMessage());
        }
    }

    @FuzzTest(maxDuration = "60s")
    void archiveBytes(byte[] data) throws IOException {
        Path file = Files.createTempFile("nexus-fuzz", ".jar");
        try {
            Files.write(file, data);
            AnalysisResult result = analyzer.analyze(file, OPTIONS);
            assertNotNull(result.artifact());
            assertTrue(result.diagnostics().stream().noneMatch(d -> d.message() == null));
        } catch (InputRejectedException expected) {
            assertNotNull(expected.getMessage());
        } finally {
            Files.deleteIfExists(file);
        }
    }
}
