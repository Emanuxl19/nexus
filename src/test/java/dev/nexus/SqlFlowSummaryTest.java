package dev.nexus;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.nexus.bytecode.ClassFileParser;
import dev.nexus.bytecode.ParseBudget;
import dev.nexus.bytecode.ParsedClass;
import dev.nexus.bytecode.SqlFlowPass;
import dev.nexus.domain.ClassOrigin;
import dev.nexus.domain.SqlFlow;
import dev.nexus.testing.Fixtures;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Untrusted values passed through helper methods of other classes, via return summaries. */
class SqlFlowSummaryTest {

    private static List<ParsedClass> parse(ParseBudget budget, String... classes) {
        List<ParsedClass> parsed = new ArrayList<>();
        for (String name : classes) {
            parsed.add(new ClassFileParser().parse(Fixtures.classBytes(name), name + ".class",
                    ClassOrigin.APPLICATION, null, s -> false, budget));
        }
        return SqlFlowPass.complete(parsed);
    }

    private static List<String> flowMethods(List<ParsedClass> parsed) {
        return parsed.stream().flatMap(p -> p.sqlFlows().stream()).map(f -> f.method().name()).sorted().toList();
    }

    @Test
    void helpersThatPassParametersOrInputOnAreFollowed() {
        List<ParsedClass> parsed = parse(new ParseBudget(100_000, 100_000), "fixtures/sqlflow/HelperCallers",
                "fixtures/sqlflow/SqlHelper");
        assertEquals(List.of("viaConditionalHelper", "viaInputHelper", "viaWrap"), flowMethods(parsed));
        SqlFlow wrap = parsed.stream().flatMap(p -> p.sqlFlows().stream())
                .filter(f -> f.method().name().equals("viaWrap")).findFirst().orElseThrow();
        assertEquals("parameter 1 java.lang.String", wrap.sources().get(0).detail());
        SqlFlow input = parsed.stream().flatMap(p -> p.sqlFlows().stream())
                .filter(f -> f.method().name().equals("viaInputHelper")).findFirst().orElseThrow();
        assertTrue(input.sources().get(0).detail().endsWith("(returns input)"));
        assertTrue(parsed.stream().allMatch(p -> p.retained() == null));
    }

    @Test
    void withoutTheHelperClassItsCallsStayOpaque() {
        List<ParsedClass> parsed = parse(new ParseBudget(100_000, 100_000), "fixtures/sqlflow/HelperCallers");
        assertTrue(flowMethods(parsed).isEmpty());
    }

    @Test
    void whenTheRetentionCapIsReachedTheClassIsScannedAtOnceWithoutSummaries() {
        List<ParsedClass> parsed = parse(new ParseBudget(100_000, 100_000, 0), "fixtures/sqlflow/QueryRepository",
                "fixtures/sqlflow/HelperCallers", "fixtures/sqlflow/SqlHelper");
        assertEquals(5, parsed.stream().flatMap(p -> p.sqlFlows().stream())
                .filter(f -> f.method().className().endsWith("QueryRepository")).count());
        assertTrue(parsed.stream().flatMap(p -> p.sqlFlows().stream())
                .noneMatch(f -> f.method().className().endsWith("HelperCallers")));
    }
}
