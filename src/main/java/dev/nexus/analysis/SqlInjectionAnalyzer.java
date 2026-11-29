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
 * Turns data flows into SQL injection candidates. A candidate says that a string built from untrusted input
 * reaches the SQL argument of a database call inside one method; it never says the code is exploitable.
 */
public final class SqlInjectionAnalyzer {

    private static final List<String> LIMITATIONS = List.of(
            "Data flow follows helper methods of the artifact: returned values up to four levels deep, and values that reach a"
                    + " database call through any depth of calls, and String fields of the same class that an external read"
                    + " stores;"
                    + " fields set from a parameter, other fields, most collections, overriding methods and"
                    + " reflection are not followed",
            "A parameter counts as untrusted only in a method that nothing in the artifact calls; a method reached only"
                    + " through reflection, injection or an overriding method may be wrongly treated as called",
            "Flow-insensitive for string builders: an append that runs after the query may be counted; conditions are"
                    + " evaluated only for integer constants",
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
            findings.add(factory.create(Finding.SQL_INJECTION_CANDIDATE, EvidenceStatus.INFERRED, subject, value,
                    evidence, LIMITATIONS));
        }
        return findings;
    }
}
