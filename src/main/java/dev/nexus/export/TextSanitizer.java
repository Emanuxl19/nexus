package dev.nexus.export;

/**
 * Text read from an artifact (names, paths, annotation values) is untrusted. These helpers make it safe to place
 * in each output format without changing what a reader sees for ordinary text.
 */
public final class TextSanitizer {

    private TextSanitizer() {
    }

    /** Replaces unpaired surrogates, which cannot be encoded as UTF-8. */
    public static String wellFormed(String text) {
        StringBuilder out = null;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            boolean lone;
            if (Character.isHighSurrogate(c)) {
                lone = i + 1 >= text.length() || !Character.isLowSurrogate(text.charAt(i + 1));
                if (!lone) {
                    if (out != null) {
                        out.append(c).append(text.charAt(i + 1));
                    }
                    i++;
                    continue;
                }
            } else {
                lone = Character.isLowSurrogate(c);
            }
            if (lone && out == null) {
                out = new StringBuilder(text.length()).append(text, 0, i);
            }
            if (out != null) {
                out.append(lone ? '�' : c);
            }
        }
        return out == null ? text : out.toString();
    }

    /**
     * Makes control and non-characters visible as a literal backslash-u escape, so the text is valid in XML 1.0 and
     * cannot drive a terminal or break a line-oriented format.
     */
    public static String visible(String text) {
        String clean = wellFormed(text);
        StringBuilder out = null;
        for (int i = 0; i < clean.length(); i++) {
            char c = clean.charAt(i);
            boolean hidden = Character.isISOControl(c) || c == '￾' || c == '￿' || c == ' '
                    || c == ' '
                    // FORMAT covers bidirectional overrides and zero-width characters, which can disguise a name.
                    || Character.getType(c) == Character.FORMAT;
            if (hidden && out == null) {
                out = new StringBuilder(clean.length() + 8).append(clean, 0, i);
            }
            if (out != null) {
                if (hidden) {
                    out.append(String.format("\\u%04X", (int) c));
                } else {
                    out.append(c);
                }
            }
        }
        return out == null ? clean : out.toString();
    }

    /** Escapes text for use inside Markdown prose or table cells, including raw HTML and automatic links. */
    public static String markdown(String text) {
        String clean = visible(text);
        StringBuilder out = new StringBuilder(clean.length() + 16);
        for (int i = 0; i < clean.length(); i++) {
            char c = clean.charAt(i);
            switch (c) {
                case '<' -> out.append("&lt;");
                case '>' -> out.append("&gt;");
                case '&' -> out.append("&amp;");
                case '\\', '`', '*', '_', '[', ']', '|', '~', '$', '#', '!', '@' -> out.append('\\').append(c);
                case '.' -> {
                    // "www." starts an automatic link in GitHub-flavoured Markdown.
                    if (i >= 3 && clean.regionMatches(true, i - 3, "www", 0, 3)) {
                        out.append('\\');
                    }
                    out.append(c);
                }
                case '/' -> {
                    // "://" would be turned into a clickable link by most renderers.
                    if (i > 0 && clean.charAt(i - 1) == ':') {
                        out.append('\\');
                    }
                    out.append(c);
                }
                default -> out.append(c);
            }
        }
        return out.toString();
    }
}
