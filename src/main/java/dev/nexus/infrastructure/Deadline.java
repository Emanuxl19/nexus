package dev.nexus.infrastructure;

/** Cooperative time budget: callers poll it between units of work. It cannot interrupt a running parser. */
public final class Deadline {

    private final long startNanos;
    private final long budgetNanos;

    private Deadline(long budgetMillis) {
        this.startNanos = System.nanoTime();
        this.budgetNanos = budgetMillis * 1_000_000L;
    }

    public static Deadline startingNow(long budgetMillis) {
        return new Deadline(budgetMillis);
    }

    public boolean expired() {
        return System.nanoTime() - startNanos >= budgetNanos;
    }
}
