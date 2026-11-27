package dev.nexus.infrastructure;

import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;

public final class ToolInfo {

    public static final String NAME = "nexus";

    private static final String VERSION = loadVersion();

    private ToolInfo() {
    }

    public static String version() {
        return VERSION;
    }

    private static String loadVersion() {
        try (InputStream in = ToolInfo.class.getResourceAsStream("/nexus.properties")) {
            if (in == null) {
                return "unknown";
            }
            Properties properties = new Properties();
            properties.load(in);
            String version = properties.getProperty("version", "unknown").trim();
            return version.startsWith("${") ? "unknown" : version;
        } catch (IOException e) {
            return "unknown";
        }
    }
}
