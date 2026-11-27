package dev.nexus.domain;

public record AnalysisOptions(int targetJava, boolean includeLibs, AnalysisLimits limits) {

    public static final int DEFAULT_TARGET_JAVA = 21;

    public AnalysisOptions {
        if (targetJava < 8 || targetJava > 99) {
            throw new IllegalArgumentException("targetJava must be between 8 and 99");
        }
        if (limits == null) {
            throw new IllegalArgumentException("limits are required");
        }
    }

    public static AnalysisOptions defaults() {
        return new AnalysisOptions(DEFAULT_TARGET_JAVA, false, AnalysisLimits.defaults());
    }

    public AnalysisOptions withTargetJava(int value) {
        return new AnalysisOptions(value, includeLibs, limits);
    }

    public AnalysisOptions withIncludeLibs(boolean value) {
        return new AnalysisOptions(targetJava, value, limits);
    }

    public AnalysisOptions withLimits(AnalysisLimits value) {
        return new AnalysisOptions(targetJava, includeLibs, value);
    }
}
