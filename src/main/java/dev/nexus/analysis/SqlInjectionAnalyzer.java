package dev.nexus.analysis;

import dev.nexus.domain.Evidence;
import dev.nexus.domain.EvidenceStatus;
import dev.nexus.domain.Finding;
import dev.nexus.domain.SqlFlow;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Turns data flows into candidates: SQL injection, path traversal, server-side request forgery and command injection. A candidate says
 * that a string built from untrusted input reaches the sensitive argument of a call inside one method; it never says
 * the code is exploitable.
 */
public final class SqlInjectionAnalyzer {

    private static final String FLOW_SCOPE =
            "Data flow follows helper methods of the artifact: returned values up to four levels deep, and values that reach a"
                    + " sensitive call through any depth of calls, and String fields of the same class that an external read"
                    + " stores;"
                    + " fields set from a parameter, other fields, most collections, overriding methods and"
                    + " reflection are not followed";
    private static final String PARAMETERS =
            "A parameter counts as untrusted only in a method that nothing in the artifact calls; a method reached only"
                    + " through reflection, injection or an overriding method may be wrongly treated as called";
    private static final String CONDITIONS =
            "Flow-insensitive for string builders: an append that runs after the call may be counted; conditions are"
                    + " evaluated only for integer constants";

    private static final List<String> SQL_LIMITATIONS = List.of(FLOW_SCOPE, PARAMETERS, CONDITIONS,
            "Candidate, not a confirmed vulnerability; exploitability is not verified");
    private static final List<String> PATH_LIMITATIONS = List.of(FLOW_SCOPE, PARAMETERS, CONDITIONS,
            "Validation between the input and the file call (normalisation, an allow-list, a prefix check) is not"
                    + " evaluated; a constant prefix does not stop a relative path",
            "Candidate, not a confirmed vulnerability; exploitability is not verified");
    private static final List<String> SSRF_LIMITATIONS = List.of(FLOW_SCOPE, PARAMETERS, CONDITIONS,
            "Whether the scheme or the host is restricted before the request is not evaluated",
            "Candidate, not a confirmed vulnerability; exploitability is not verified");

    private static final List<String> COMMAND_LIMITATIONS = List.of(FLOW_SCOPE, PARAMETERS, CONDITIONS,
            "Escaping, quoting or an allow-list between the input and the command is not evaluated; the shell that runs"
                    + " the command, and whether the command is parsed by one, are not known",
            "Elements stored in an array or list that is created in the same method are followed; arrays and lists that"
                    + " arrive from parameters, fields or calls are not",
            "Candidate, not a confirmed vulnerability; exploitability is not verified");

    public List<Finding> analyze(List<SqlFlow> flows, FindingFactory factory) {
        List<Finding> findings = new ArrayList<>(flows.size());
        for (SqlFlow flow : flows) {
            Map<String, Object> value = new LinkedHashMap<>();
            value.put("sink", flow.sinkOwner() + "#" + flow.sinkName());
            value.put("construction", flow.construction());
            value.put("viaHelper", flow.viaHelper());
            List<Map<String, Object>> sources = new ArrayList<>();
            for (SqlFlow.FlowSource source : flow.sources()) {
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("kind", source.kind());
                item.put("detail", source.detail());
                sources.add(item);
            }
            value.put("sources", sources);
            List<String> fragments = new ArrayList<>();
            for (String fragment : flow.fragments()) {
                fragments.add(SqlText.redact(fragment));
            }
            value.put("fragments", fragments);
            String subject = flow.method().display() + "@" + flow.instructionOrdinal();
            Evidence evidence = new Evidence(flow.method().entry(), flow.method().className(),
                    flow.method().name(), flow.method().descriptor(), flow.sourceLine(), flow.instructionOrdinal(),
                    Evidence.CLASSFILE_INSTRUCTION);
            findings.add(factory.create(kindOf(flow), EvidenceStatus.INFERRED, subject, value, evidence,
                    limitationsOf(flow)));
        }
        return findings;
    }

    private static String kindOf(SqlFlow flow) {
        return switch (flow.family()) {
            case SqlFlow.PATH -> Finding.PATH_TRAVERSAL_CANDIDATE;
            case SqlFlow.SSRF -> Finding.SSRF_CANDIDATE;
            case SqlFlow.COMMAND -> Finding.COMMAND_INJECTION_CANDIDATE;
            default -> Finding.SQL_INJECTION_CANDIDATE;
        };
    }

    private static List<String> limitationsOf(SqlFlow flow) {
        return switch (flow.family()) {
            case SqlFlow.PATH -> PATH_LIMITATIONS;
            case SqlFlow.SSRF -> SSRF_LIMITATIONS;
            case SqlFlow.COMMAND -> COMMAND_LIMITATIONS;
            default -> SQL_LIMITATIONS;
        };
    }
}
