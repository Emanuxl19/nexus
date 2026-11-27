package dev.nexus;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.nexus.analysis.CallGraphBuilder;
import dev.nexus.analysis.SqlText;
import dev.nexus.domain.AnalysisOptions;
import dev.nexus.domain.AnalysisResult;
import dev.nexus.domain.Finding;
import dev.nexus.export.GraphMlExporter;
import dev.nexus.export.JsonExporter;
import dev.nexus.export.MarkdownExporter;
import dev.nexus.export.TextSanitizer;
import dev.nexus.testing.Fixtures;
import dev.nexus.testing.JarBuilder;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

class ExportTest {

    private static final List<String> FAKE_SECRETS = List.of("S3cr3t-Pa55w0rd!", "AKIA-FAKE-KEY-123", "hunter2",
            "rm -rf", "db.internal");

    @TempDir
    Path temp;

    @Test
    void t14_hostileTextSurvivesEveryFormatAsData() throws Exception {
        AnalysisResult result = Fixtures.analyze(Fixtures.write(temp, "weird.jar", new JarBuilder()
                .manifest("Implementation-Title: <b>título</b> | 日本語")
                .add("weird/W.class", Fixtures.weirdClass())
                .build()));
        String className = Fixtures.WEIRD_CLASS.replace('/', '.');

        JsonNode json = new ObjectMapper().readTree(new JsonExporter().export(result));
        assertEquals("1.1", json.get("schemaVersion").asText());
        assertEquals(className, json.get("classes").get(0).get("name").asText());
        assertEquals(Fixtures.WEIRD_METHOD, json.get("classes").get(0).get("methods").get(0).get("name").asText());
        assertEquals(Fixtures.WEIRD_PATH, json.get("findings").get(0).get("value").get("path").asText());
        assertEquals("<b>título</b> | 日本語",
                json.get("artifact").get("manifest").get("Implementation-Title").asText());

        Document graph = parseXml(new GraphMlExporter().export(new CallGraphBuilder().build(result)));
        assertEquals("graphml", graph.getDocumentElement().getLocalName());
        List<String> labels = dataValues(graph, "node", "n_label");
        String visibleMethod = className + "#m<script>\\u0001()V";
        assertTrue(labels.contains(visibleMethod), labels.toString());
        assertTrue(labels.contains("ext.Tag<b>#do&it()V"), labels.toString());
        Set<String> nodeIds = new HashSet<>();
        NodeList nodes = graph.getElementsByTagNameNS("*", "node");
        for (int i = 0; i < nodes.getLength(); i++) {
            assertTrue(nodeIds.add(((Element) nodes.item(i)).getAttribute("id")));
        }
        NodeList edges = graph.getElementsByTagNameNS("*", "edge");
        assertEquals(result.callEdges().size(), edges.getLength());
        for (int i = 0; i < edges.getLength(); i++) {
            Element edge = (Element) edges.item(i);
            assertTrue(nodeIds.contains(edge.getAttribute("source")));
            assertTrue(nodeIds.contains(edge.getAttribute("target")));
        }

        String markdown = new String(new MarkdownExporter().export(result), StandardCharsets.UTF_8);
        assertFalse(markdown.contains("<script>"));
        assertFalse(markdown.contains("<b>"));
        assertFalse(markdown.contains("<x>"));
        assertFalse(markdown.contains("\u0001"));
        assertTrue(markdown.contains("m&lt;script&gt;\\\\u0001"));
        assertTrue(markdown.contains("/a\\|b/&lt;x&gt;&amp;y\\`z"));
        assertTrue(markdown.contains("Çlass"));
        for (String line : markdown.lines().filter(l -> l.startsWith("| GET")).toList()) {
            assertEquals(5, line.replace("\\|", "").chars().filter(c -> c == '|').count(), line);
        }
    }

    @Test
    void t14_sanitizerHandlesSurrogatesControlsAndLinks() {
        assertEquals("a�b", TextSanitizer.wellFormed("a\uD800b"));
        assertEquals("a😀b", TextSanitizer.wellFormed("a😀b"));
        assertEquals("x\\u001B[31m", TextSanitizer.visible("x\u001B[31m"));
        assertEquals("line\\u000Abreak", TextSanitizer.visible("line\nbreak"));
        assertEquals("http:\\//evil.example/\\[x\\]", TextSanitizer.markdown("http://evil.example/[x]"));
    }

    @Test
    void t15_reportsAreIdenticalAcrossRuns() {
        byte[] jar = Fixtures.bootJar().build();
        AnalysisOptions options = AnalysisOptions.defaults().withIncludeLibs(true);
        AnalysisResult first = Fixtures.analyze(Fixtures.write(temp.resolve("a"), "boot.jar", jar), options);
        AnalysisResult second = Fixtures.analyze(Fixtures.write(temp.resolve("b"), "boot.jar", jar), options);

        assertArrayEquals(new JsonExporter().export(first), new JsonExporter().export(second));
        assertArrayEquals(new MarkdownExporter().export(first), new MarkdownExporter().export(second));
        assertArrayEquals(new GraphMlExporter().export(new CallGraphBuilder().build(first)),
                new GraphMlExporter().export(new CallGraphBuilder().build(second)));
        assertEquals(first.findings().stream().map(Finding::id).toList(),
                second.findings().stream().map(Finding::id).toList());

        String json = new String(new JsonExporter().export(first), StandardCharsets.UTF_8);
        assertFalse(json.contains("\r"));
        assertFalse(json.toLowerCase().contains("timestamp") || json.contains("generatedAt"));
        assertFalse(json.contains(temp.toString()), "absolute paths must not leak into the report");
    }

    @Test
    void t15_findingIdsDependOnTheArtifactNotOnEntryOrder() {
        byte[] forward = new JarBuilder().manifest()
                .fixtureClass("", Fixtures.ORDER_CONTROLLER).fixtureClass("", Fixtures.ORDER_REPOSITORY).build();
        AnalysisResult result = Fixtures.analyze(Fixtures.write(temp, "ids.jar", forward));

        List<String> ids = new ArrayList<>(result.findings().stream().map(Finding::id).toList());
        assertEquals(ids.size(), new HashSet<>(ids).size());
        assertTrue(ids.stream().allMatch(id -> id.matches("[0-9a-f]{32}")));
        List<Finding> sorted = new ArrayList<>(result.findings());
        sorted.sort((a, b) -> (a.kind() + "\n" + a.subject() + "\n" + a.id())
                .compareTo(b.kind() + "\n" + b.subject() + "\n" + b.id()));
        assertEquals(sorted.stream().map(Finding::kind).toList(),
                result.findings().stream().map(Finding::kind).toList());
    }

    @Test
    void t18_secretLookingStringsAreNeitherExportedNorExecuted() throws Exception {
        AnalysisResult result = Fixtures.analyze(Fixtures.write(temp, "boot.jar", Fixtures.bootJar().build()),
                AnalysisOptions.defaults().withIncludeLibs(true));
        String json = new String(new JsonExporter().export(result), StandardCharsets.UTF_8);
        String markdown = new String(new MarkdownExporter().export(result), StandardCharsets.UTF_8);
        String graph = new String(new GraphMlExporter().export(new CallGraphBuilder().build(result)),
                StandardCharsets.UTF_8);

        for (String secret : FAKE_SECRETS) {
            assertFalse(json.contains(secret), "JSON leaks " + secret);
            assertFalse(markdown.contains(secret), "Markdown leaks " + secret);
            assertFalse(graph.contains(secret), "GraphML leaks " + secret);
        }

        List<String> sql = result.findings().stream().filter(f -> f.kind().equals(Finding.SQL_STRING))
                .map(f -> String.valueOf(f.value().get("sql"))).sorted().toList();
        assertEquals(List.of("SELECT customer FROM orders WHERE id = ?",
                "SELECT id FROM users WHERE api_key = '<redacted>' AND password=<redacted>"), sql);

        Finding jdbc = result.findings().stream()
                .filter(f -> f.kind().equals(Finding.JDBC_CALL) && "prepareStatement".equals(f.value().get("name")))
                .findFirst().orElseThrow();
        assertEquals("java.sql.Connection", jdbc.value().get("owner"));
        assertEquals("findCustomer", jdbc.evidence().get(0).methodName());
        assertNotNull(jdbc.evidence().get(0).sourceLine());
        assertNotNull(jdbc.evidence().get(0).instructionOrdinal());
        assertTrue(result.findings().stream().anyMatch(f -> f.kind().equals(Finding.JDBC_CALL)
                && "executeQuery".equals(f.value().get("name"))));

        Finding transactional = result.findings().stream()
                .filter(f -> f.kind().equals(Finding.TRANSACTIONAL_ANNOTATION)).findFirst().orElseThrow();
        assertEquals("fixtures.data.OrderRepository#findCustomer(J)Ljava/lang/String;", transactional.subject());
        assertEquals("METHOD", transactional.value().get("scope"));

        JsonNode tree = new ObjectMapper().readTree(json);
        for (JsonNode finding : tree.get("findings")) {
            assertTrue(finding.get("evidence").size() > 0);
            assertFalse(finding.get("evidence").get(0).get("entry").isNull());
            assertFalse(finding.get("limitations").isEmpty());
        }
    }

    @Test
    void t18_sqlHeuristicKeepsOnlyStatementsAndRedactsLiterals() {
        assertTrue(SqlText.looksLikeSql("select a, b from t where c = ?"));
        assertTrue(SqlText.looksLikeSql("  INSERT INTO audit (who) VALUES (?)"));
        assertTrue(SqlText.looksLikeSql("UPDATE users SET name = ? WHERE id = ?"));
        assertFalse(SqlText.looksLikeSql("select an option"));
        assertFalse(SqlText.looksLikeSql("password=hunter2"));
        assertFalse(SqlText.looksLikeSql("update available: restart to apply"));
        assertEquals("UPDATE users SET token=<redacted> WHERE name = '<redacted>' AND pwd = ?",
                SqlText.redact("UPDATE users SET token=abc123 WHERE name = 'O''Brien' AND pwd = ?"));
        assertEquals(240, SqlText.redact("SELECT x FROM t WHERE " + "a = ? AND ".repeat(100)).length());
    }

    private static Document parseXml(byte[] xml) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
        return factory.newDocumentBuilder().parse(new ByteArrayInputStream(xml));
    }

    private static List<String> dataValues(Document document, String parent, String key) {
        List<String> values = new ArrayList<>();
        NodeList data = document.getElementsByTagNameNS("*", "data");
        for (int i = 0; i < data.getLength(); i++) {
            Element element = (Element) data.item(i);
            if (key.equals(element.getAttribute("key"))
                    && parent.equals(element.getParentNode().getLocalName())) {
                values.add(element.getTextContent());
            }
        }
        return values;
    }
}
