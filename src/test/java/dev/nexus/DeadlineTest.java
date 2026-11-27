package dev.nexus;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.nexus.archive.ArchiveScan;
import dev.nexus.archive.ArchiveScanner;
import dev.nexus.archive.ClassEntry;
import dev.nexus.domain.AnalysisOptions;
import dev.nexus.domain.Diagnostic;
import dev.nexus.infrastructure.Deadline;
import dev.nexus.infrastructure.DiagnosticLog;
import dev.nexus.testing.Fixtures;
import dev.nexus.testing.JarBuilder;
import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

/** The time budget, driven by a clock the test controls so that nothing depends on how fast the machine is. */
class DeadlineTest {

    private static final long MILLI = 1_000_000L;

    @Test
    void budgetExpiresWhenTheElapsedTimeReachesIt() {
        AtomicLong now = new AtomicLong(500 * MILLI);
        Deadline deadline = Deadline.withClock(10, now::get);

        assertFalse(deadline.expired());
        now.addAndGet(10 * MILLI - 1);
        assertFalse(deadline.expired());
        now.addAndGet(1);
        assertTrue(deadline.expired());
    }

    @Test
    void zeroBudgetIsExpiredAtOnceAndAHugeOneNeverOverflows() {
        AtomicLong now = new AtomicLong();

        assertTrue(Deadline.withClock(0, now::get).expired());
        Deadline huge = Deadline.withClock(Long.MAX_VALUE, now::get);
        now.set(Long.MAX_VALUE - 1);
        assertFalse(huge.expired());
    }

    @Test
    void budgetIsCheckedBetweenTheEntriesOfANestedLibrary() {
        byte[] library = new JarBuilder()
                .add("lib/First.class", Fixtures.classBytes(Fixtures.SHAPE))
                .add("lib/Second.class", Fixtures.classBytes(Fixtures.CIRCLE))
                .build();
        byte[] jar = new JarBuilder().manifest().add("BOOT-INF/lib/slow-1.0.jar", library).build();
        // The clock advances one millisecond per reading. Readings: construction, manifest, library, then one per
        // entry inside the library. A budget of 4 ms is used up at the check before the second inner entry.
        AtomicLong readings = new AtomicLong();
        Deadline deadline = Deadline.withClock(4, () -> readings.getAndIncrement() * MILLI);
        DiagnosticLog log = new DiagnosticLog(100);
        List<ClassEntry> delivered = new ArrayList<>();

        ArchiveScan scan = new ArchiveScanner().scan(new ByteArrayInputStream(jar),
                AnalysisOptions.defaults().withIncludeLibs(true), deadline, log, delivered::add);

        assertTrue(scan.stoppedByLimit());
        assertEquals(List.of("TIME_BUDGET_EXCEEDED"), log.sorted().stream().map(Diagnostic::code).toList());
        assertEquals(List.of("BOOT-INF/lib/slow-1.0.jar!/lib/First.class"),
                delivered.stream().map(ClassEntry::path).toList());
        assertEquals(1, scan.libraries().size());
    }
}
