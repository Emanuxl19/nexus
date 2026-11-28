package dev.nexus.infrastructure;

import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;

public final class ToolInfo {

    public static final String NAME = "nexus";

    private static final String VERSION = load("version");
    private static final String DECOMPILER_VERSION = load("decompiler.version");

    private ToolInfo() {
    }

    public static String version() {
        return VERSION;
    }

    /** Version of the bundled decompiler library. */
    public static String decompilerVersion() {
        return DECOMPILER_VERSION;
    }

    private static String load(String key) {
        try (InputStream in = ToolInfo.class.getResourceAsStream("/nexus.properties")) {
            if (in == null) {
                return "unknown";
            }
            Properties properties = new Properties();
            properties.load(in);
            String version = properties.getProperty(key, "unknown").trim();
            return version.startsWith("${") ? "unknown" : version;
        } catch (IOException e) {
            return "unknown";
        }
    }
}
