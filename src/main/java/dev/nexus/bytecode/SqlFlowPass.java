package dev.nexus.bytecode;

import dev.nexus.domain.SqlFlow;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Second pass of the SQL data-flow analysis. Run once all classes are parsed: every class that calls a database sink
 * is scanned with the return summaries of all application methods, which lets a helper in another class pass an
 * untrusted value on. Summaries are matched by the symbolic owner of the call, so a method overridden in a subclass
 * is not considered.
 */
public final class SqlFlowPass {

    private SqlFlowPass() {
    }

    public static List<ParsedClass> complete(List<ParsedClass> classes) {
        Map<String, ReturnSummary> summaries = new HashMap<>();
        for (ParsedClass item : classes) {
            item.summaries().forEach(summaries::putIfAbsent);
        }
        List<ParsedClass> completed = new ArrayList<>(classes.size());
        for (ParsedClass item : classes) {
            if (item.retained() == null) {
                completed.add(item);
                continue;
            }
            SqlFlowScanner.Result result = item.retained().scan(summaries);
            List<SqlFlow> flows = new ArrayList<>(item.sqlFlows());
            flows.addAll(result.flows());
            completed.add(item.withFlows(flows, item.flowMethodsSkipped() + result.skippedMethods()));
        }
        return completed;
    }
}
