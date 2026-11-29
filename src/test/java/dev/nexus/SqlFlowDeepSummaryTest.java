package dev.nexus;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.nexus.bytecode.ClassFileParser;
import dev.nexus.bytecode.ParseBudget;
import dev.nexus.bytecode.ParsedClass;
import dev.nexus.bytecode.SqlFlowPass;
import dev.nexus.domain.ClassOrigin;
import dev.nexus.domain.SqlFlow;
import dev.nexus.testing.Fixtures;
import java.util.List;
import org.junit.jupiter.api.Test;

/** A returned value is followed through several helper levels, and a field written from a helper is followed too. */
class SqlFlowDeepSummaryTest {

    private static ParsedClass chain() {
        ParsedClass parsed = new ClassFileParser().parse(Fixtures.classBytes("fixtures/sqlflow/ReturnChain"),
                "fixtures/sqlflow/ReturnChain.class", ClassOrigin.APPLICATION, null, s -> false,
                new ParseBudget(100_000, 100_000));
        return SqlFlowPass.complete(List.of(parsed)).get(0);
    }

    private static List<String> flagged(ParsedClass done) {
        return done.sqlFlows().stream().map(SqlFlow::method).map(m -> m.name()).sorted().toList();
    }

    @Test
    void aReturnedValueIsFollowedThroughSeveralHelperLevels() {
        List<String> flagged = flagged(chain());
        assertEquals(true, flagged.contains("runsLevel3"));
        assertEquals(true, flagged.contains("runsLevel4"));
    }

    @Test
    void theNumberOfLevelsIsBoundedAndTheLimitIsReported() {
        ParsedClass done = chain();
        assertEquals(false, flagged(done).contains("runsLevel5"));
        assertEquals(1, done.flowMethodsSkipped());
    }

    @Test
    void aFieldWrittenFromAReturnSummaryIsFollowed() {
        assertEquals(true, flagged(chain()).contains("runsStored"));
    }
}
