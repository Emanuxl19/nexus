package dev.nexus.analysis;

/** Infers artifactId and version from names like {@code artifact-1.2.3.jar}, refusing ambiguous names. */
final class FileNameCoordinates {

    private FileNameCoordinates() {
    }

    /**
     * Returns {artifactId, version}, or null when the name has no version part or more than one place where a
     * version could start (for example {@code log4j-1.2-api-2.20.0.jar}).
     */
    static String[] infer(String fileName) {
        if (!fileName.endsWith(".jar")) {
            return null;
        }
        String base = fileName.substring(0, fileName.length() - ".jar".length());
        int split = -1;
        for (int i = 0; i < base.length() - 1; i++) {
            if (base.charAt(i) == '-' && Character.isDigit(base.charAt(i + 1))) {
                if (split >= 0) {
                    return null;
                }
                split = i;
            }
        }
        if (split <= 0) {
            return null;
        }
        return new String[] {base.substring(0, split), base.substring(split + 1)};
    }
}
