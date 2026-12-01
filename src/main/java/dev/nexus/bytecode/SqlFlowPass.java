package dev.nexus.bytecode;

import dev.nexus.domain.CallSite;
import dev.nexus.domain.SqlFlow;
import dev.nexus.domain.SqlFlow.FlowSource;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Second pass of the SQL data-flow analysis. Run once all classes are parsed, in three steps:
 *
 * <ol>
 * <li>every class that was kept is scanned with the return summaries of all application methods, which lets a helper
 * in another class pass an untrusted value on;
 * <li>the methods whose parameter reaches a database call are propagated through the calls between them until nothing
 * changes (the sets only grow, so this terminates), so a chain of helpers is followed to its end;
 * <li>a finding is reported where the value is actually untrusted: at the call that passes an external value to such
 * a method, and inside a method only when nothing in the artifact calls it (an entry point, whose callers are
 * unknown). A parameter is not counted as a source in a method that the artifact itself calls, because the verdict
 * belongs to its callers.
 * </ol>
 *
 * Methods are matched by the symbolic owner of the call, so a method overridden in a subclass is not considered, and
 * calls made through reflection, lambdas or frameworks are not seen.
 */
public final class SqlFlowPass {

    private static final int MAX_CALL_FLOWS = 200_000;
    private static final int MAX_SUMMARY_ROUNDS = 3;
    /** Types the request framework fills through setters: Struts 2 actions and Struts 1 form beans. */
    private static final Set<String> BINDING_ROOTS = Set.of("com.opensymphony.xwork2.ActionSupport",
            "com.opensymphony.xwork2.Action", "org.apache.struts.action.ActionForm");
    private static final List<String> FAMILIES = List.of(SqlFlow.SQL, SqlFlow.PATH, SqlFlow.SSRF,
            SqlFlow.COMMAND);

    private SqlFlowPass() {
    }

    public static List<ParsedClass> complete(List<ParsedClass> classes) {
        Map<String, ReturnSummary> summaries = new HashMap<>();
        Set<String> called = new HashSet<>();
        for (ParsedClass item : classes) {
            item.summaries().forEach(summaries::putIfAbsent);
            for (CallSite site : item.callSites()) {
                if (site.owner() != null && !isSelfCall(site)) {
                    called.add(site.owner() + "." + site.name() + site.descriptor());
                }
            }
        }
        List<SqlFlow> flows = new ArrayList<>();
        List<CallFlow> callFlows = new ArrayList<>();
        Map<String, Set<Integer>> sinkParams = new HashMap<>();
        Map<String, Integer> skipped = new HashMap<>();
        Set<String> requestBound = requestBound(classes);
        deepen(classes, summaries, skipped, requestBound);
        for (ParsedClass item : classes) {
            flows.addAll(item.sqlFlows());
            if (item.retained() == null) {
                continue;
            }
            SqlFlowScanner.Result result = item.retained().scan(summaries, requestBound);
            flows.addAll(result.flows());
            result.sinkParams().forEach((key, value) -> sinkParams.computeIfAbsent(key, k -> new TreeSet<>())
                    .addAll(value));
            int extra = result.skippedMethods();
            if (callFlows.size() + result.callFlows().size() <= MAX_CALL_FLOWS) {
                callFlows.addAll(result.callFlows());
            } else if (!result.callFlows().isEmpty()) {
                extra++;
            }
            skipped.merge(item.info().entry(), extra, Integer::sum);
        }
        propagate(callFlows, sinkParams);
        for (CallFlow call : callFlows) {
            for (String family : FAMILIES) {
                Set<Integer> sinkArgs = sinkParams.get(SqlFlowScanner.sinkKey(family, call.calleeKey()));
                if (sinkArgs != null && sinkArgs.contains(call.argIndex())
                        && !call.callerKey().equals(call.calleeKey())) {
                    String construction = call.concatenation() ? SqlFlow.CONCATENATION : SqlFlow.DIRECT;
                    flows.add(new SqlFlow(call.caller(), call.instructionOrdinal(), call.sourceLine(),
                            call.calleeOwner(), call.calleeName(), construction, call.sources(), call.fragments(),
                            true, family));
                }
            }
        }

        Map<String, Set<SqlFlow>> byEntry = new HashMap<>();
        for (SqlFlow flow : flows) {
            SqlFlow kept = withoutCallerParameters(flow, called);
            if (kept != null) {
                byEntry.computeIfAbsent(flow.method().entry(), key -> new LinkedHashSet<>()).add(kept);
            }
        }
        List<ParsedClass> completed = new ArrayList<>(classes.size());
        for (ParsedClass item : classes) {
            String entry = item.info().entry();
            int extra = skipped.getOrDefault(entry, 0);
            completed.add(item.withFlows(List.copyOf(byEntry.getOrDefault(entry, Set.of())),
                    item.flowMethodsSkipped() + extra));
        }
        return completed;
    }

    /**
     * Recomputes the return summaries of the retained classes with the summaries of the previous round, so that a
     * method returning the result of another summarised method is followed through several levels. Each round adds one
     * level and looks only at methods that call something learned in the round before. After
     * {@link #MAX_SUMMARY_ROUNDS} rounds one more is computed and not applied: if it still learns something, the
     * deeper chains are not followed and one skipped method is counted. A method whose deeper contribution cannot be
     * computed is counted once.
     */
    private static void deepen(List<ParsedClass> classes, Map<String, ReturnSummary> summaries,
            Map<String, Integer> skipped, Set<String> requestBound) {
        Set<String> changed = new HashSet<>(summaries.keySet());
        Set<String> lostSeen = new HashSet<>();
        for (int round = 0; round <= MAX_SUMMARY_ROUNDS; round++) {
            Map<String, ReturnSummary> learned = new HashMap<>();
            java.util.TreeMap<String, String> owner = new java.util.TreeMap<>();
            for (ParsedClass item : classes) {
                if (item.retained() == null) {
                    continue;
                }
                SqlFlowScanner.Resummary result = item.retained().resummarize(summaries, changed, requestBound);
                for (String key : result.lost()) {
                    if (lostSeen.add(key)) {
                        skipped.merge(item.info().entry(), 1, Integer::sum);
                    }
                }
                for (Map.Entry<String, ReturnSummary> entry : result.summaries().entrySet()) {
                    if (!entry.getValue().equals(summaries.get(entry.getKey()))) {
                        learned.merge(entry.getKey(), entry.getValue(), SqlFlowScanner::merge);
                        owner.putIfAbsent(entry.getKey(), item.info().entry());
                    }
                }
            }
            if (learned.isEmpty()) {
                return;
            }
            if (round == MAX_SUMMARY_ROUNDS) {
                skipped.merge(owner.firstEntry().getValue(), 1, Integer::sum);
                return;
            }
            summaries.putAll(learned);
            changed = learned.keySet();
        }
    }

    /**
     * Names of the classes of the artifact whose superclasses and interfaces, followed through the artifact, reach a
     * type the request framework binds: a field such a class exposes through a setter is filled from the request.
     */
    private static Set<String> requestBound(List<ParsedClass> classes) {
        Map<String, List<String>> children = new HashMap<>();
        for (ParsedClass item : classes) {
            java.util.stream.Stream
                    .concat(item.info().interfaces().stream(), java.util.stream.Stream.ofNullable(item.info().superName()))
                    .forEach(above -> children.computeIfAbsent(above, key -> new ArrayList<>()).add(item.info().name()));
        }
        Set<String> bound = new HashSet<>();
        java.util.ArrayDeque<String> pending = new java.util.ArrayDeque<>(BINDING_ROOTS);
        while (!pending.isEmpty()) {
            for (String below : children.getOrDefault(pending.poll(), List.of())) {
                if (bound.add(below)) {
                    pending.add(below);
                }
            }
        }
        return bound;
    }

    private static boolean isSelfCall(CallSite site) {
        return site.caller().className().equals(site.owner()) && site.caller().name().equals(site.name())
                && site.caller().descriptor().equals(site.descriptor());
    }

    /** A method whose parameter reaches a database call makes its callers' matching arguments reach it too. */
    private static void propagate(List<CallFlow> callFlows, Map<String, Set<Integer>> sinkParams) {
        boolean changed;
        do {
            changed = false;
            for (CallFlow call : callFlows) {
                for (String family : FAMILIES) {
                    Set<Integer> sinkArgs = sinkParams.get(SqlFlowScanner.sinkKey(family, call.calleeKey()));
                    if (!call.callerParams().isEmpty() && sinkArgs != null && sinkArgs.contains(call.argIndex())) {
                        changed |= sinkParams
                                .computeIfAbsent(SqlFlowScanner.sinkKey(family, call.callerKey()), key -> new TreeSet<>())
                                .addAll(call.callerParams());
                    }
                }
            }
        } while (changed);
    }

    /** Drops parameter sources of a method the artifact calls; null when no source remains. */
    private static SqlFlow withoutCallerParameters(SqlFlow flow, Set<String> called) {
        String key = flow.method().className() + "." + flow.method().name() + flow.method().descriptor();
        if (!called.contains(key)) {
            return flow;
        }
        List<FlowSource> kept = new ArrayList<>();
        for (FlowSource source : flow.sources()) {
            if (!source.kind().equals(FlowSource.PARAMETER)) {
                kept.add(source);
            }
        }
        if (kept.isEmpty()) {
            return null;
        }
        return new SqlFlow(flow.method(), flow.instructionOrdinal(), flow.sourceLine(), flow.sinkOwner(),
                flow.sinkName(), flow.construction(), kept, flow.fragments(), flow.viaHelper(), flow.family());
    }
}
