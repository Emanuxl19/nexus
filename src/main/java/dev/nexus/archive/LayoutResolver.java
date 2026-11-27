package dev.nexus.archive;

/** Classifies archive entry names according to the plain JAR, multi-release and Spring Boot layouts. */
public final class LayoutResolver {

    public static final String BOOT_PREFIX = "BOOT-INF/";
    public static final String BOOT_CLASSES = "BOOT-INF/classes/";
    public static final String WAR_PREFIX = "WEB-INF/";
    public static final String WAR_CLASSES = "WEB-INF/classes/";
    public static final String VERSIONS_PREFIX = "META-INF/versions/";
    public static final String MANIFEST = "META-INF/MANIFEST.MF";

    public enum EntryKind {
        MANIFEST,
        POM_PROPERTIES,
        NESTED_JAR,
        ROOT_CLASS,
        APP_CLASS,
        VERSIONED_CLASS,
        LIBRARY_CLASS,
        MODULE_DESCRIPTOR,
        OTHER
    }

    /** {@code logicalPath} is the class path the entry stands for; {@code release} is set for versioned entries. */
    public record EntryRole(EntryKind kind, String logicalPath, Integer release) {

        static EntryRole of(EntryKind kind) {
            return new EntryRole(kind, null, null);
        }
    }

    private LayoutResolver() {
    }

    public static EntryRole classify(String name) {
        if (name.equals(MANIFEST)) {
            return EntryRole.of(EntryKind.MANIFEST);
        }
        if (name.startsWith("META-INF/maven/") && name.endsWith("/pom.properties")) {
            return EntryRole.of(EntryKind.POM_PROPERTIES);
        }
        if (name.endsWith(".jar")) {
            return EntryRole.of(EntryKind.NESTED_JAR);
        }
        if (!name.endsWith(".class")) {
            return EntryRole.of(EntryKind.OTHER);
        }
        if (name.equals("module-info.class") || name.endsWith("/module-info.class")) {
            return EntryRole.of(EntryKind.MODULE_DESCRIPTOR);
        }
        if (name.startsWith(VERSIONS_PREFIX)) {
            return versioned(name);
        }
        if (name.startsWith("META-INF/")) {
            return EntryRole.of(EntryKind.OTHER);
        }
        if (name.startsWith(BOOT_CLASSES)) {
            return new EntryRole(EntryKind.APP_CLASS, name, null);
        }
        return new EntryRole(EntryKind.ROOT_CLASS, name, null);
    }

    /** Path a class is expected at, relative to its class root, used to compare with the declared class name. */
    public static String classPathWithinRoot(String logicalPath) {
        if (logicalPath.startsWith(BOOT_CLASSES)) {
            return logicalPath.substring(BOOT_CLASSES.length());
        }
        if (logicalPath.startsWith(WAR_CLASSES)) {
            return logicalPath.substring(WAR_CLASSES.length());
        }
        return logicalPath;
    }

    private static EntryRole versioned(String name) {
        int start = VERSIONS_PREFIX.length();
        int slash = name.indexOf('/', start);
        if (slash < 0) {
            return EntryRole.of(EntryKind.OTHER);
        }
        String number = name.substring(start, slash);
        if (number.isEmpty() || number.length() > 3 || !number.chars().allMatch(c -> c >= '0' && c <= '9')) {
            return EntryRole.of(EntryKind.OTHER);
        }
        return new EntryRole(EntryKind.VERSIONED_CLASS, name.substring(slash + 1), Integer.parseInt(number));
    }
}
