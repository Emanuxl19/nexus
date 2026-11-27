package dev.nexus.bytecode;

/**
 * Caps how many call sites and retained strings one analysis may accumulate across all class files, so a small,
 * highly compressible input cannot grow the in-memory model without bound.
 */
public final class ParseBudget {

    private long remainingCallSites;
    private long remainingStrings;
    private boolean exceeded;

    public ParseBudget(long maxCallSites, long maxStrings) {
        this.remainingCallSites = maxCallSites;
        this.remainingStrings = maxStrings;
    }

    boolean takeCallSite() {
        if (remainingCallSites <= 0) {
            exceeded = true;
            return false;
        }
        remainingCallSites--;
        return true;
    }

    boolean takeString() {
        if (remainingStrings <= 0) {
            exceeded = true;
            return false;
        }
        remainingStrings--;
        return true;
    }

    /** True when at least one call site or string was dropped. */
    public boolean exceeded() {
        return exceeded;
    }
}
