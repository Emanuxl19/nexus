package dev.nexus.bytecode;

import dev.nexus.domain.FlowRules;
import java.util.Map;

/**
 * The bytes of a class whose SQL data flow is analysed after every class has been read, so that return summaries of
 * methods in other classes are available. The bytes are copied in and never handed out.
 */
public final class RetainedClass {

    private final byte[] bytes;
    private final String entry;
    private final FlowRules rules;

    RetainedClass(byte[] bytes, String entry, FlowRules rules) {
        this.rules = rules;
        this.bytes = bytes.clone();
        this.entry = entry;
    }

    SqlFlowScanner.Resummary resummarize(Map<String, ReturnSummary> known, java.util.Set<String> changed,
            java.util.Set<String> requestBound) {
        return new SqlFlowScanner(rules).resummarize(bytes, known, changed, requestBound);
    }

    SqlFlowScanner.Result scan(Map<String, ReturnSummary> summaries, java.util.Set<String> requestBound) {
        return new SqlFlowScanner(rules).scan(bytes, entry, summaries, requestBound);
    }
}
