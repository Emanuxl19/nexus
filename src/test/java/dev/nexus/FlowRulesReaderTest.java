package dev.nexus;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.nexus.domain.FlowRules;
import dev.nexus.infrastructure.FlowRulesReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The rules file is not trusted: anything unexpected is refused, with a message that does not echo the content. */
class FlowRulesReaderTest {

    @TempDir
    Path temp;

    private static FlowRules parse(String json) {
        return FlowRulesReader.parse(json.getBytes(StandardCharsets.UTF_8));
    }

    private static String message(String json) {
        return assertThrows(IllegalArgumentException.class, () -> parse(json)).getMessage();
    }

    @Test
    void aCompleteFileIsRead() {
        FlowRules rules = parse("""
                {"version": 1,
                 "inputs": [{"owner": "org.acme.web.Params", "methods": ["raw", "text"], "kind": "ENVIRONMENT"}],
                 "sinks": [{"owner": "org.acme.Db", "methods": ["run"], "argument": 2}],
                 "propagators": [{"owner": "org/acme/Codec", "methods": ["decode"]}]}""");
        assertEquals("org/acme/web/Params", rules.inputs().get(0).owner());
        assertEquals(Set.of("raw", "text"), rules.inputs().get(0).methods());
        assertEquals("ENVIRONMENT", rules.inputs().get(0).kind());
        assertEquals(2, rules.sinks().get(0).argument());
        assertEquals("org/acme/Codec", rules.propagators().get(0).owner());
        assertEquals(64, rules.fingerprint().length());
        assertEquals(3, rules.count());
    }

    @Test
    void theKindDefaultsToInputApiAndTheSinkArgumentToNone() {
        FlowRules rules = parse("""
                {"version": 1, "inputs": [{"owner": "a.B", "methods": ["m"]}],
                 "sinks": [{"owner": "a.C", "methods": ["m"]}]}""");
        assertEquals("INPUT_API", rules.inputs().get(0).kind());
        assertEquals(null, rules.sinks().get(0).argument());
    }

    @Test
    void aFileWithoutRulesIsEmpty() {
        assertTrue(parse("{\"version\": 1}").isEmpty());
        assertTrue(FlowRules.none().isEmpty());
    }

    @Test
    void theSameFileGivesTheSameFingerprintAndADifferentOneAnotherFingerprint() {
        String a = "{\"version\": 1}";
        assertEquals(parse(a).fingerprint(), parse(a).fingerprint());
        assertTrue(!parse(a).fingerprint().equals(parse("{\"version\": 1 }").fingerprint()));
    }

    @Test
    void structuralProblemsAreRefused() {
        assertEquals("the flow rules file is not valid JSON", message("{"));
        assertEquals("the flow rules file must be a JSON object", message("[]"));
        assertEquals("unknown field in the file", message("{\"version\": 1, \"extra\": []}"));
        assertEquals("version must be 1", message("{}"));
        assertEquals("version must be 1", message("{\"version\": 2}"));
        assertEquals("version must be 1", message("{\"version\": \"1\"}"));
        assertEquals("inputs must be a list", message("{\"version\": 1, \"inputs\": {}}"));
        assertEquals("the flow rules file is not valid JSON", message("{\"version\": 1, \"version\": 1}"));
    }

    @Test
    void ruleProblemsAreRefused() {
        assertEquals("unknown field in an input rule",
                message("{\"version\": 1, \"inputs\": [{\"owner\": \"a.B\", \"methods\": [\"m\"], \"x\": 1}]}"));
        assertEquals("unknown field in a sink rule",
                message("{\"version\": 1, \"sinks\": [{\"owner\": \"a.B\", \"methods\": [\"m\"], \"kind\": \"x\"}]}"));
        assertEquals("an input rule must be a JSON object", message("{\"version\": 1, \"inputs\": [1]}"));
        assertEquals("owner must be text", message("{\"version\": 1, \"inputs\": [{\"methods\": [\"m\"]}]}"));
        assertEquals("methods must be a list of names",
                message("{\"version\": 1, \"inputs\": [{\"owner\": \"a.B\"}]}"));
        assertEquals("methods must be a list of names",
                message("{\"version\": 1, \"inputs\": [{\"owner\": \"a.B\", \"methods\": [1]}]}"));
        assertEquals("a rule needs between 1 and 100 method names",
                message("{\"version\": 1, \"inputs\": [{\"owner\": \"a.B\", \"methods\": []}]}"));
        assertEquals("invalid class name",
                message("{\"version\": 1, \"inputs\": [{\"owner\": \"a.B;c\", \"methods\": [\"m\"]}]}"));
        assertEquals("invalid class name",
                message("{\"version\": 1, \"inputs\": [{\"owner\": \"../x\", \"methods\": [\"m\"]}]}"));
        assertEquals("invalid method name",
                message("{\"version\": 1, \"inputs\": [{\"owner\": \"a.B\", \"methods\": [\"a b\"]}]}"));
        assertEquals("kind must be one of [DATABASE, ENVIRONMENT, INPUT_API]",
                message("{\"version\": 1, \"inputs\": [{\"owner\": \"a.B\", \"methods\": [\"m\"], \"kind\": "
                        + "\"PARAMETER\"}]}"));
        assertEquals("argument must be an integer",
                message("{\"version\": 1, \"sinks\": [{\"owner\": \"a.B\", \"methods\": [\"m\"], \"argument\": "
                        + "\"0\"}]}"));
        assertEquals("argument must be between 0 and 254",
                message("{\"version\": 1, \"sinks\": [{\"owner\": \"a.B\", \"methods\": [\"m\"], \"argument\": "
                        + "-1}]}"));
        assertEquals("argument must be between 0 and 254",
                message("{\"version\": 1, \"sinks\": [{\"owner\": \"a.B\", \"methods\": [\"m\"], \"argument\": "
                        + "255}]}"));
    }

    @Test
    void messagesDoNotEchoTheFileContent() {
        String secret = "SuperSecretName";
        String text = message("{\"version\": 1, \"inputs\": [{\"owner\": \"" + secret + ";\", \"methods\": [\"m\"]}]}");
        assertTrue(!text.contains(secret));
    }

    @Test
    void sizeAndCountAreLimited() {
        StringBuilder many = new StringBuilder("{\"version\": 1, \"inputs\": [");
        for (int i = 0; i < FlowRules.MAX_RULES + 1; i++) {
            many.append(i == 0 ? "" : ",").append("{\"owner\": \"a.B\", \"methods\": [\"m\"]}");
        }
        many.append("]}");
        assertEquals("more than 500 rules", message(many.toString()));
        byte[] huge = new byte[FlowRulesReader.MAX_BYTES + 1];
        assertThrows(IllegalArgumentException.class, () -> FlowRulesReader.parse(huge));
    }

    @Test
    void theRulesAcrossListsAreCountedTogether() {
        StringBuilder text = new StringBuilder("{\"version\": 1, \"inputs\": [");
        for (int i = 0; i < 300; i++) {
            text.append(i == 0 ? "" : ",").append("{\"owner\": \"a.B\", \"methods\": [\"m\"]}");
        }
        text.append("], \"sinks\": [");
        for (int i = 0; i < 201; i++) {
            text.append(i == 0 ? "" : ",").append("{\"owner\": \"a.B\", \"methods\": [\"m\"]}");
        }
        text.append("]}");
        assertEquals("more than 500 rules", message(text.toString()));
    }

    private static String rule(String owner, String methods) {
        return "{\"version\": 1, \"inputs\": [{\"owner\": \"" + owner + "\", \"methods\": " + methods + "}]}";
    }

    @Test
    void theLimitsAreExactAtTheirBoundaries() {
        String owner300 = "a".repeat(300);
        assertEquals(300, parse(rule(owner300, "[\"m\"]")).inputs().get(0).owner().length());
        assertEquals("invalid class name", message(rule("a".repeat(301), "[\"m\"]")));
        String methods100 = "[" + String.join(",", java.util.stream.IntStream.range(0, 100)
                .mapToObj(i -> "\"m" + i + "\"").toList()) + "]";
        assertEquals(100, parse(rule("a.B", methods100)).inputs().get(0).methods().size());
        String methods101 = "[" + String.join(",", java.util.stream.IntStream.range(0, 101)
                .mapToObj(i -> "\"m" + i + "\"").toList()) + "]";
        assertEquals("a rule needs between 1 and 100 method names", message(rule("a.B", methods101)));
        assertEquals(200, parse(rule("a.B", "[\"" + "m".repeat(200) + "\"]")).inputs().get(0).methods().iterator()
                .next().length());
        assertEquals("invalid method name", message(rule("a.B", "[\"" + "m".repeat(201) + "\"]")));
    }

    @Test
    void theSinkArgumentIsAcceptedAtBothEnds() {
        String head = "{\"version\": 1, \"sinks\": [{\"owner\": \"a.B\", \"methods\": [\"m\"], \"argument\": ";
        assertEquals(0, parse(head + "0}]}").sinks().get(0).argument());
        assertEquals(254, parse(head + "254}]}").sinks().get(0).argument());
    }

    @Test
    void exactlyTheMaximumNumberOfRulesIsAccepted() {
        StringBuilder text = new StringBuilder("{\"version\": 1, \"inputs\": [");
        for (int i = 0; i < 300; i++) {
            text.append(i == 0 ? "" : ",").append("{\"owner\": \"a.B\", \"methods\": [\"m\"]}");
        }
        text.append("], \"sinks\": [");
        for (int i = 0; i < 200; i++) {
            text.append(i == 0 ? "" : ",").append("{\"owner\": \"a.B\", \"methods\": [\"m\"]}");
        }
        text.append("]}");
        assertEquals(500, parse(text.toString()).count());
        StringBuilder one = new StringBuilder("{\"version\": 1, \"propagators\": [");
        for (int i = 0; i < FlowRules.MAX_RULES; i++) {
            one.append(i == 0 ? "" : ",").append("{\"owner\": \"a.B\", \"methods\": [\"m\"]}");
        }
        one.append("]}");
        assertEquals(500, parse(one.toString()).count());
    }

    @Test
    void aFileOfExactlyTheMaximumSizeIsAcceptedAndOneByteMoreIsNot() {
        byte[] exact = new byte[FlowRulesReader.MAX_BYTES];
        java.util.Arrays.fill(exact, (byte) ' ');
        byte[] json = "{\"version\": 1}".getBytes(StandardCharsets.UTF_8);
        System.arraycopy(json, 0, exact, 0, json.length);
        assertTrue(FlowRulesReader.parse(exact).isEmpty());
        byte[] over = java.util.Arrays.copyOf(exact, exact.length + 1);
        over[exact.length] = ' ';
        assertThrows(IllegalArgumentException.class, () -> FlowRulesReader.parse(over));
    }

    @Test
    void theThreeListsAreAddedTogetherAgainstTheMaximum() {
        String one = "{\"owner\": \"a.B\", \"methods\": [\"m\"]}";
        String two = String.join(",", java.util.Collections.nCopies(200, one));
        String three = String.join(",", java.util.Collections.nCopies(101, one));
        assertEquals("more than 500 rules", message("{\"version\": 1, \"inputs\": [" + two + "], \"sinks\": [" + two
                + "], \"propagators\": [" + three + "]}"));
    }

    @Test
    void aPropagatorRuleWithAnUnknownFieldIsRefused() {
        assertEquals("unknown field in a propagator rule", message("{\"version\": 1, \"propagators\": ["
                + "{\"owner\": \"a.B\", \"methods\": [\"m\"], \"kind\": \"INPUT_API\"}]}"));
    }

    @Test
    void contentAfterTheJsonObjectIsRefused() {
        assertEquals("the flow rules file is not valid JSON", message("{\"version\": 1} garbage"));
        assertEquals("the flow rules file is not valid JSON", message("{\"version\": 1}{\"version\": 1}"));
    }

    @Test
    void aByteOrderMarkIsAccepted() {
        byte[] json = "{\"version\": 1}".getBytes(StandardCharsets.UTF_8);
        byte[] withBom = new byte[json.length + 3];
        withBom[0] = (byte) 0xEF;
        withBom[1] = (byte) 0xBB;
        withBom[2] = (byte) 0xBF;
        System.arraycopy(json, 0, withBom, 3, json.length);
        assertTrue(FlowRulesReader.parse(withBom).isEmpty());
    }

    @Test
    void theKindIsNeverEchoedAndANullKindIsRefusedCleanly() {
        String text = message("{\"version\": 1, \"inputs\": [{\"owner\": \"a.B\", \"methods\": [\"m\"], \"kind\": "
                + "\"\\u001b[31mred\"}]}");
        assertTrue(!text.contains("red") && !text.contains("\u001b"));
        assertThrows(IllegalArgumentException.class, () -> new FlowRules.InputRule("a.B", Set.of("m"), null));
    }

    @Test
    void onlyARegularFileIsRead() {
        assertEquals("the flow rules file is not a regular file",
                assertThrows(IllegalArgumentException.class, () -> FlowRulesReader.read(temp)).getMessage());
    }

    @Test
    void aFileOnDiskIsReadAndAMissingOrOversizedFileIsRefused() throws Exception {
        Path file = temp.resolve("rules.json");
        Files.writeString(file, "{\"version\": 1}");
        assertTrue(FlowRulesReader.read(file).isEmpty());
        assertEquals("the flow rules file is not a regular file", assertThrows(IllegalArgumentException.class,
                () -> FlowRulesReader.read(temp.resolve("missing.json"))).getMessage());
        Path big = temp.resolve("big.json");
        Files.write(big, new byte[FlowRulesReader.MAX_BYTES + 1]);
        assertTrue(assertThrows(IllegalArgumentException.class, () -> FlowRulesReader.read(big)).getMessage()
                .contains("larger than"));
    }
}
