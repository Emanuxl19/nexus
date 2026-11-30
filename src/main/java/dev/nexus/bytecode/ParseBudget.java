package dev.nexus.bytecode;

/**
 * Caps how many call sites and retained strings one analysis may accumulate across all class files, so a small,
 * highly compressible input cannot grow the in-memory model without bound.
 */
public final class ParseBudget {

    private long remainingCallSites;
    private long remainingStrings;
    private static final long DEFAULT_RETAINED_BYTES = 256L * 1024 * 1024;
    private long remainingRetainedBytes;
    private long remainingOtherBytes;
    private boolean exceeded;

    public ParseBudget(long maxCallSites, long maxStrings) {
        this(maxCallSites, maxStrings, DEFAULT_RETAINED_BYTES);
    }

    /** {@code maxRetainedBytes} caps the class bytes kept for the second SQL-flow pass. */
    public ParseBudget(long maxCallSites, long maxStrings, long maxRetainedBytes) {
        this.remainingRetainedBytes = maxRetainedBytes;
        this.remainingOtherBytes = maxRetainedBytes;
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

    /** Whether the bytes of one more class may wait for the second SQL-flow pass; a refusal is not an overflow. */
    boolean takeRetainedBytes(long size) {
        if (size > remainingRetainedBytes) {
            return false;
        }
        remainingRetainedBytes -= size;
        return true;
    }

    /**
     * Like {@link #takeRetainedBytes} for a class that only reaches file or request destinations. It has its own
     * allowance, so file-handling classes cannot use up the room the SQL classes need.
     */
    boolean takeRetainedOtherBytes(long size) {
        if (size > remainingOtherBytes) {
            return false;
        }
        remainingOtherBytes -= size;
        return true;
    }

    /** True when at least one call site or string was dropped. */
    public boolean exceeded() {
        return exceeded;
    }
}
