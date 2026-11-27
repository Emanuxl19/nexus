package dev.nexus.archive;

/** Archive entry names are attacker-controlled text. They are only compared and reported, never used as file paths. */
public final class EntryNames {

    private EntryNames() {
    }

    /** Returns why the name is unsafe to interpret as a relative archive path, or null when it is acceptable. */
    public static String unsafeReason(String name) {
        if (name.isEmpty()) {
            return "empty entry name";
        }
        if (name.indexOf('\\') >= 0) {
            return "entry name contains a backslash";
        }
        if (name.startsWith("/")) {
            return "entry name is absolute";
        }
        if (name.length() >= 2 && name.charAt(1) == ':' && Character.isLetter(name.charAt(0))) {
            return "entry name starts with a drive letter";
        }
        for (int i = 0; i < name.length(); i++) {
            if (Character.isISOControl(name.charAt(i))) {
                return "entry name contains a control character";
            }
        }
        for (String segment : name.split("/", -1)) {
            if (segment.equals("..") || segment.equals(".")) {
                return "entry name contains a relative path segment";
            }
        }
        return null;
    }

    public static String fileName(String entry) {
        int slash = entry.lastIndexOf('/');
        return slash < 0 ? entry : entry.substring(slash + 1);
    }
}
