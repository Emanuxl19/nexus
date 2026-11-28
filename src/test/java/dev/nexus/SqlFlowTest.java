package dev.nexus;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.nexus.bytecode.ClassFileParser;
import dev.nexus.bytecode.ParseBudget;
import dev.nexus.bytecode.ParsedClass;
import dev.nexus.domain.ClassOrigin;
import dev.nexus.domain.SqlFlow;
import dev.nexus.testing.Fixtures;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** SQL data flow inside one method, checked against the fixture class read as bytes. */
class SqlFlowTest {

    private static Map<String, SqlFlow> byMethod;
    private static ParsedClass parsed;

    @BeforeAll
    static void parse() {
        parsed = dev.nexus.bytecode.SqlFlowPass.complete(List.of(new ClassFileParser().parse(
                Fixtures.classBytes("fixtures/sqlflow/QueryRepository"), "fixtures/sqlflow/QueryRepository.class",
                ClassOrigin.APPLICATION, null, s -> false, new ParseBudget(100_000, 100_000)))).get(0);
        byMethod = parsed.sqlFlows().stream()
                .collect(Collectors.toMap(f -> f.method().name(), Function.identity()));
    }

    @Test
    void reportsExactlyTheMethodsThatBuildSqlFromUntrustedInput() {
        assertEquals(List.of("concatenated", "direct", "fromReader", "viaBuilder", "viaFormat"),
                byMethod.keySet().stream().sorted().toList());
        assertEquals(5, parsed.sqlFlows().size());
        assertEquals(0, parsed.flowMethodsSkipped());
    }

    @Test
    void concatenationNamesTheParameterAndTheSink() {
        SqlFlow flow = byMethod.get("concatenated");
        assertEquals(SqlFlow.CONCATENATION, flow.construction());
        assertEquals("java.sql.Statement", flow.sinkOwner());
        assertEquals("executeQuery", flow.sinkName());
        assertEquals("parameter 1 java.lang.String", flow.sources().get(0).detail());
        assertEquals(SqlFlow.FlowSource.PARAMETER, flow.sources().get(0).kind());
        assertTrue(flow.fragments().stream().anyMatch(f -> f.startsWith("SELECT id FROM users")));
        assertTrue(flow.sourceLine() != null);
    }

    @Test
    void builderAppendsAcrossStatementsAreFollowed() {
        SqlFlow flow = byMethod.get("viaBuilder");
        assertEquals(SqlFlow.CONCATENATION, flow.construction());
        assertEquals(1, flow.sources().size());
        assertEquals("parameter 1 java.lang.String", flow.sources().get(0).detail());
    }

    @Test
    void formatArgumentsAreFollowed() {
        assertEquals("parameter 1 java.lang.String", byMethod.get("viaFormat").sources().get(0).detail());
    }

    @Test
    void aParameterPassedUnchangedIsDirect() {
        SqlFlow flow = byMethod.get("direct");
        assertEquals(SqlFlow.DIRECT, flow.construction());
        assertEquals("java.sql.Connection", flow.sinkOwner());
    }

    @Test
    void inputApisAreSources() {
        SqlFlow flow = byMethod.get("fromReader");
        assertEquals(SqlFlow.FlowSource.INPUT_API, flow.sources().get(0).kind());
        assertEquals("java.io.BufferedReader.readLine", flow.sources().get(0).detail());
    }

    @Test
    void libraryClassesAreNotScanned() {
        ParsedClass library = new ClassFileParser().parse(Fixtures.classBytes("fixtures/sqlflow/QueryRepository"),
                "x.class", ClassOrigin.LIBRARY, null, s -> false, new ParseBudget(1000, 1000));
        assertTrue(library.sqlFlows().isEmpty());
    }

    @org.junit.jupiter.api.io.TempDir
    java.nio.file.Path temp;

    @Test
    void candidatesAreReportedAsInferredFindingsWithRedactedFragmentsAndLimitations() throws Exception {
        dev.nexus.domain.AnalysisResult result = Fixtures.analyze(Fixtures.write(temp, "sql.jar",
                new dev.nexus.testing.JarBuilder().manifest().fixtureClass("", "fixtures/sqlflow/QueryRepository").build()));

        List<dev.nexus.domain.Finding> candidates = result.findings().stream()
                .filter(f -> f.kind().equals(dev.nexus.domain.Finding.SQL_INJECTION_CANDIDATE)).toList();
        assertEquals(5, candidates.size());
        dev.nexus.domain.Finding first = candidates.stream()
                .filter(f -> f.subject().startsWith("fixtures.sqlflow.QueryRepository#concatenated")).findFirst()
                .orElseThrow();
        assertEquals(dev.nexus.domain.EvidenceStatus.INFERRED, first.status());
        assertEquals("java.sql.Statement#executeQuery", first.value().get("sink"));
        assertTrue(first.limitations().size() >= 3);
        assertEquals("concatenated", first.evidence().get(0).methodName());

        String markdown = new String(new dev.nexus.export.MarkdownExporter().export(result),
                java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(markdown.replace("\\", "").contains("SQL_INJECTION_CANDIDATE"));
        assertTrue(markdown.contains("java.sql.Statement") && markdown.contains("CONCATENATION"));
        String json = new String(new dev.nexus.export.JsonExporter().export(result),
                java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(json.contains("\"sources\""));
    }
}
