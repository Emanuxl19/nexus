package dev.nexus.bytecode;

import dev.nexus.domain.CallSite;
import dev.nexus.domain.ClassInfo;
import dev.nexus.domain.SecurityObservation;
import dev.nexus.domain.SqlFlow;
import dev.nexus.domain.StringConstant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * {@code flowMethodsSkipped} counts methods whose SQL data flow was not analysed (too large, not analysable or too
 * deep). {@code summaries} and {@code retained} feed {@link SqlFlowPass}: a class that calls a sink waits there until
 * every class is read; {@code retained} is null once its flows are in {@code sqlFlows}. {@code observations} are the
 * weak-crypto, weak-random, hard-coded-secret and insecure-cookie patterns found in the class.
 */
public record ParsedClass(ClassInfo info, List<CallSite> callSites, List<StringConstant> strings,
        List<SqlFlow> sqlFlows, int flowMethodsSkipped, Map<String, ReturnSummary> summaries,
        RetainedClass retained, List<SecurityObservation> observations) {

    /** Copies every collection so that the record cannot be changed through the caller's reference. */
    public ParsedClass {
        callSites = Collections.unmodifiableList(new ArrayList<>(callSites));
        strings = Collections.unmodifiableList(new ArrayList<>(strings));
        sqlFlows = Collections.unmodifiableList(new ArrayList<>(sqlFlows));
        summaries = Collections.unmodifiableMap(new TreeMap<>(summaries));
        observations = Collections.unmodifiableList(new ArrayList<>(observations));
    }

    public ParsedClass(ClassInfo info, List<CallSite> callSites, List<StringConstant> strings, List<SqlFlow> sqlFlows,
            int flowMethodsSkipped, Map<String, ReturnSummary> summaries, RetainedClass retained) {
        this(info, callSites, strings, sqlFlows, flowMethodsSkipped, summaries, retained, List.of());
    }

    public ParsedClass(ClassInfo info, List<CallSite> callSites, List<StringConstant> strings) {
        this(info, callSites, strings, List.of(), 0, Map.of(), null, List.of());
    }

    public ParsedClass withInfo(ClassInfo replacement) {
        return new ParsedClass(replacement, callSites, strings, sqlFlows, flowMethodsSkipped, summaries, retained,
                observations);
    }

    ParsedClass withFlows(List<SqlFlow> flows, int skipped) {
        return new ParsedClass(info, callSites, strings, flows, skipped, summaries, null, observations);
    }

    ParsedClass withObservations(SecurityScanner.Scan scan) {
        return new ParsedClass(info, callSites, strings, sqlFlows, flowMethodsSkipped + scan.skipped(), summaries,
                retained, scan.observations());
    }
}
