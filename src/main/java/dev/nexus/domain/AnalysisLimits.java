package dev.nexus.domain;

/**
 * Resource limits applied while reading an artifact. Size and count limits are enforced on bytes actually read;
 * the time budget is cooperative and is not a sandbox.
 */
public record AnalysisLimits(
        long maxInputBytes,
        int maxEntries,
        long maxEntryBytes,
        long maxNestedJarBytes,
        long maxTotalBytes,
        int maxNestedDepth,
        long timeBudgetMillis,
        int maxFindings,
        int maxCallEdges,
        int maxDiagnostics) {

    private static final long MIB = 1024L * 1024L;

    public AnalysisLimits {
        requirePositive(maxInputBytes, "maxInputBytes");
        requirePositive(maxEntries, "maxEntries");
        requirePositive(maxEntryBytes, "maxEntryBytes");
        requirePositive(maxNestedJarBytes, "maxNestedJarBytes");
        requirePositive(maxTotalBytes, "maxTotalBytes");
        requirePositive(maxFindings, "maxFindings");
        requirePositive(maxCallEdges, "maxCallEdges");
        requirePositive(maxDiagnostics, "maxDiagnostics");
        if (maxNestedDepth < 0 || maxNestedDepth > 1) {
            throw new IllegalArgumentException("maxNestedDepth must be 0 or 1");
        }
        if (timeBudgetMillis < 0) {
            throw new IllegalArgumentException("timeBudgetMillis must not be negative");
        }
    }

    public static AnalysisLimits defaults() {
        return new AnalysisLimits(256 * MIB, 25_000, 16 * MIB, 64 * MIB, 512 * MIB, 1, 60_000L,
                100_000, 2_000_000, 1_000);
    }

    public AnalysisLimits withMaxInputBytes(long value) {
        return new AnalysisLimits(value, maxEntries, maxEntryBytes, maxNestedJarBytes, maxTotalBytes,
                maxNestedDepth, timeBudgetMillis, maxFindings, maxCallEdges, maxDiagnostics);
    }

    public AnalysisLimits withMaxEntries(int value) {
        return new AnalysisLimits(maxInputBytes, value, maxEntryBytes, maxNestedJarBytes, maxTotalBytes,
                maxNestedDepth, timeBudgetMillis, maxFindings, maxCallEdges, maxDiagnostics);
    }

    public AnalysisLimits withMaxEntryBytes(long value) {
        return new AnalysisLimits(maxInputBytes, maxEntries, value, maxNestedJarBytes, maxTotalBytes,
                maxNestedDepth, timeBudgetMillis, maxFindings, maxCallEdges, maxDiagnostics);
    }

    public AnalysisLimits withMaxNestedJarBytes(long value) {
        return new AnalysisLimits(maxInputBytes, maxEntries, maxEntryBytes, value, maxTotalBytes,
                maxNestedDepth, timeBudgetMillis, maxFindings, maxCallEdges, maxDiagnostics);
    }

    public AnalysisLimits withMaxTotalBytes(long value) {
        return new AnalysisLimits(maxInputBytes, maxEntries, maxEntryBytes, maxNestedJarBytes, value,
                maxNestedDepth, timeBudgetMillis, maxFindings, maxCallEdges, maxDiagnostics);
    }

    public AnalysisLimits withMaxNestedDepth(int value) {
        return new AnalysisLimits(maxInputBytes, maxEntries, maxEntryBytes, maxNestedJarBytes, maxTotalBytes,
                value, timeBudgetMillis, maxFindings, maxCallEdges, maxDiagnostics);
    }

    public AnalysisLimits withTimeBudgetMillis(long value) {
        return new AnalysisLimits(maxInputBytes, maxEntries, maxEntryBytes, maxNestedJarBytes, maxTotalBytes,
                maxNestedDepth, value, maxFindings, maxCallEdges, maxDiagnostics);
    }

    public AnalysisLimits withMaxFindings(int value) {
        return new AnalysisLimits(maxInputBytes, maxEntries, maxEntryBytes, maxNestedJarBytes, maxTotalBytes,
                maxNestedDepth, timeBudgetMillis, value, maxCallEdges, maxDiagnostics);
    }

    public AnalysisLimits withMaxCallEdges(int value) {
        return new AnalysisLimits(maxInputBytes, maxEntries, maxEntryBytes, maxNestedJarBytes, maxTotalBytes,
                maxNestedDepth, timeBudgetMillis, maxFindings, value, maxDiagnostics);
    }

    public AnalysisLimits withMaxDiagnostics(int value) {
        return new AnalysisLimits(maxInputBytes, maxEntries, maxEntryBytes, maxNestedJarBytes, maxTotalBytes,
                maxNestedDepth, timeBudgetMillis, maxFindings, maxCallEdges, value);
    }

    private static void requirePositive(long value, String name) {
        if (value <= 0) {
            throw new IllegalArgumentException(name + " must be positive");
        }
    }
}
