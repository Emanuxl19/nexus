package dev.nexus.analysis;

import java.util.regex.Pattern;

/**
 * Heuristics for string constants that look like SQL. Only such strings are ever kept or exported, and quoted
 * literals and credential-like assignments inside them are redacted first.
 */
public final class SqlText {

    static final int MAX_EXPORTED_LENGTH = 240;
    private static final int MAX_INSPECTED_LENGTH = 4096;

    private static final Pattern STATEMENT = Pattern.compile(
            "^\\s*(?:select\\s[^;]*\\sfrom\\s|insert\\s+into\\s|update\\s[^;]*\\sset\\s|delete\\s+from\\s"
                    + "|merge\\s+into\\s|create\\s+table\\s|alter\\s+table\\s|drop\\s+table\\s|\\{?\\s*call\\s)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern QUOTED = Pattern.compile("'(?:[^']|'')*'");
    private static final Pattern UNTERMINATED = Pattern.compile("['\"].*$", Pattern.DOTALL);
    private static final Pattern NUMBER = Pattern.compile("(?<![\\w.])\\d[\\d.]*(?![\\w])");
    private static final String MASK = "\u0000";
    private static final Pattern DOUBLE_QUOTED = Pattern.compile("\"[^\"]*\"");
    private static final Pattern CREDENTIAL = Pattern.compile(
            "\\b(password|passwd|pwd|secret|token|api_?key|access_?key)\\b(\\s*=\\s*)(?![?:']|<redacted>)[^\\s,;)]+",
            Pattern.CASE_INSENSITIVE);

    private SqlText() {
    }

    public static boolean looksLikeSql(String text) {
        if (text.length() < 12) {
            return false;
        }
        String head = text.length() > MAX_INSPECTED_LENGTH ? text.substring(0, MAX_INSPECTED_LENGTH) : text;
        return STATEMENT.matcher(head).find();
    }

    public static String redact(String sql) {
        String head = sql.length() > MAX_INSPECTED_LENGTH ? sql.substring(0, MAX_INSPECTED_LENGTH) : sql;
        // Complete literals are masked first so that a remaining quote can only be an unterminated one.
        String redacted = QUOTED.matcher(head).replaceAll(MASK);
        redacted = DOUBLE_QUOTED.matcher(redacted).replaceAll(MASK);
        redacted = UNTERMINATED.matcher(redacted).replaceAll(MASK);
        redacted = NUMBER.matcher(redacted).replaceAll("<redacted>");
        redacted = redacted.replace(MASK, "'<redacted>'");
        redacted = CREDENTIAL.matcher(redacted).replaceAll("$1$2<redacted>");
        redacted = redacted.replaceAll("\\s+", " ").trim();
        return redacted.length() > MAX_EXPORTED_LENGTH ? redacted.substring(0, MAX_EXPORTED_LENGTH) : redacted;
    }

    public static boolean truncated(String sql) {
        return sql.length() > MAX_INSPECTED_LENGTH || redact(sql).length() >= MAX_EXPORTED_LENGTH;
    }
}
