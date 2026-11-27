package dev.nexus.infrastructure;

import java.util.function.LongSupplier;

/** Cooperative time budget: callers poll it between units of work. It cannot interrupt a running parser. */
public final class Deadline {

    private static final long NANOS_PER_MILLI = 1_000_000L;

    private final LongSupplier nanoClock;
    private final long startNanos;
    private final long budgetNanos;

    private Deadline(long budgetMillis, LongSupplier nanoClock) {
        this.nanoClock = nanoClock;
        this.startNanos = nanoClock.getAsLong();
        // A budget too large to express in nanoseconds means "no deadline", not an immediate one.
        this.budgetNanos = budgetMillis > Long.MAX_VALUE / NANOS_PER_MILLI ? Long.MAX_VALUE
                : budgetMillis * NANOS_PER_MILLI;
    }

    public static Deadline startingNow(long budgetMillis) {
        return new Deadline(budgetMillis, System::nanoTime);
    }

    /** Same as {@link #startingNow(long)} with the time source supplied by the caller; exists for tests. */
    public static Deadline withClock(long budgetMillis, LongSupplier nanoClock) {
        return new Deadline(budgetMillis, nanoClock);
    }

    public boolean expired() {
        return nanoClock.getAsLong() - startNanos >= budgetNanos;
    }
}
