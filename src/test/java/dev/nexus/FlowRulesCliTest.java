package dev.nexus;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.nexus.cli.NexusCli;
import dev.nexus.testing.Fixtures;
import dev.nexus.testing.JarBuilder;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.Opcodes;

/** The command line reads the rules file, applies it, reports that it did, and refuses a bad file. */
class FlowRulesCliTest {

    @TempDir
    Path temp;

    private record Run(int code, String out, String err) {
    }

    private static Run run(String... args) {
        StringWriter out = new StringWriter();
        StringWriter err = new StringWriter();
        int code = NexusCli.run(args, new PrintWriter(out), new PrintWriter(err));
        return new Run(code, out.toString(), err.toString());
    }

    private Path jar() {
        byte[] bytes = SqlFlowRulesTest.generate("(Ljava/sql/Statement;Lx/Web;)V", m -> {
            m.visitVarInsn(Opcodes.ALOAD, 0);
            m.visitVarInsn(Opcodes.ALOAD, 1);
            m.visitLdcInsn("a");
            m.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "x/Web", "param", "(Ljava/lang/String;)Ljava/lang/String;", false);
            m.visitMethodInsn(Opcodes.INVOKEINTERFACE, "java/sql/Statement", "execute", "(Ljava/lang/String;)Z", true);
            m.visitInsn(Opcodes.POP);
        });
        return Fixtures.write(temp.resolve("in"), "app.jar", new JarBuilder().add("x/Gen.class", bytes).build());
    }

    private JsonNode analyze(Path jar, String name, String... extra) throws Exception {
        Path out = temp.resolve(name);
        String[] args = new String[5 + extra.length];
        args[0] = "analyze";
        args[1] = jar.toString();
        args[2] = "--out";
        args[3] = out.toString();
        args[4] = "--format=json";
        System.arraycopy(extra, 0, args, 5, extra.length);
        assertEquals(0, run(args).code());
        return new ObjectMapper().readTree(Files.readString(out.resolve("nexus-report.json")));
    }

    private static long sqlFindings(JsonNode report) {
        long count = 0;
        for (JsonNode finding : report.get("findings")) {
            if (finding.get("kind").asText().equals("SQL_INJECTION_CANDIDATE")) {
                count++;
            }
        }
        return count;
    }

    private static boolean hasDiagnostic(JsonNode report, String code) {
        for (JsonNode diagnostic : report.get("diagnostics")) {
            if (diagnostic.get("code").asText().equals(code)) {
                return true;
            }
        }
        return false;
    }

    @Test
    void theRulesFileTurnsAnUnknownWrapperIntoAnInputAndTheReportSaysSo() throws Exception {
        Path jar = jar();
        JsonNode without = analyze(jar, "without");
        assertEquals(0, sqlFindings(without));
        assertFalse(hasDiagnostic(without, "FLOW_RULES_APPLIED"));

        Path rules = Files.writeString(temp.resolve("rules.json"),
                "{\"version\": 1, \"inputs\": [{\"owner\": \"x.Web\", \"methods\": [\"param\"]}]}");
        JsonNode with = analyze(jar, "with", "--flow-rules", rules.toString());
        assertEquals(1, sqlFindings(with));
        assertTrue(hasDiagnostic(with, "FLOW_RULES_APPLIED"));
        String text = with.toString();
        assertFalse(text.contains("rules.json"));
        String message = "";
        for (JsonNode diagnostic : with.get("diagnostics")) {
            if (diagnostic.get("code").asText().equals("FLOW_RULES_APPLIED")) {
                message = diagnostic.get("message").asText();
            }
        }
        assertTrue(message.matches("1 input, 0 sink and 0 propagator rules from a file with SHA-256 [0-9a-f]{64}"),
                message);
        assertFalse(text.contains(temp.toString().replace("\\", "\\\\")));
    }

    @Test
    void aClassFileIsAnalysedWithTheRulesAndAnEmptyRulesFileAddsNoDiagnostic() throws Exception {
        byte[] bytes = SqlFlowRulesTest.generate("(Ljava/sql/Statement;Lx/Web;)V", m -> {
            m.visitVarInsn(Opcodes.ALOAD, 0);
            m.visitVarInsn(Opcodes.ALOAD, 1);
            m.visitLdcInsn("a");
            m.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "x/Web", "param", "(Ljava/lang/String;)Ljava/lang/String;", false);
            m.visitMethodInsn(Opcodes.INVOKEINTERFACE, "java/sql/Statement", "execute", "(Ljava/lang/String;)Z", true);
            m.visitInsn(Opcodes.POP);
        });
        Path classFile = Fixtures.write(temp.resolve("cls"), "Gen.class", bytes);
        Path rules = Files.writeString(temp.resolve("r.json"),
                "{\"version\": 1, \"inputs\": [{\"owner\": \"x.Web\", \"methods\": [\"param\"]}]}");
        JsonNode with = analyze(classFile, "cwith", "--flow-rules", rules.toString());
        assertEquals(1, sqlFindings(with));
        assertTrue(hasDiagnostic(with, "FLOW_RULES_APPLIED"));
        Path empty = Files.writeString(temp.resolve("empty.json"), "{\"version\": 1}");
        JsonNode none = analyze(classFile, "cnone", "--flow-rules", empty.toString());
        assertEquals(0, sqlFindings(none));
        assertFalse(hasDiagnostic(none, "FLOW_RULES_APPLIED"));
    }

    @Test
    void aBadRulesFileIsAUsageError() throws Exception {
        Path bad = Files.writeString(temp.resolve("bad.json"), "{\"version\": 3}");
        Run run = run("analyze", jar().toString(), "--out", temp.resolve("o").toString(), "--flow-rules",
                bad.toString());
        assertEquals(2, run.code());
        assertTrue(run.err().contains("Invalid flow rules: version must be 1"), run.err());
        assertFalse(Files.exists(temp.resolve("o").resolve("nexus-report.json")));
        assertEquals(2, run("analyze", jar().toString(), "--out", temp.resolve("o2").toString(), "--flow-rules",
                temp.resolve("missing.json").toString()).code());
    }
}
