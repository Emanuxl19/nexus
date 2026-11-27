package dev.nexus.infrastructure;

import dev.nexus.domain.Diagnostic;
import dev.nexus.domain.Severity;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Bounded collector of diagnostics. Entries beyond the limit are counted instead of stored, and an error is never
 * forgotten even when its text is dropped.
 */
public final class DiagnosticLog {

    private static final Comparator<Diagnostic> ORDER = Comparator
            .comparing(Diagnostic::code)
            .thenComparing(d -> d.entry() == null ? "" : d.entry())
            .thenComparing(Diagnostic::message);

    private final int max;
    private final List<Diagnostic> entries = new ArrayList<>();
    private int dropped;
    private boolean errorSeen;

    public DiagnosticLog(int max) {
        this.max = max;
    }

    public void add(Diagnostic diagnostic) {
        if (diagnostic.severity() == Severity.ERROR) {
            errorSeen = true;
        }
        if (entries.size() < max) {
            entries.add(diagnostic);
        } else {
            dropped++;
        }
    }

    public void info(String code, String message, String entry) {
        add(Diagnostic.info(code, message, entry));
    }

    public void warning(String code, String message, String entry) {
        add(Diagnostic.warning(code, message, entry));
    }

    public void error(String code, String message, String entry) {
        add(Diagnostic.error(code, message, entry));
    }

    public boolean hasErrors() {
        return errorSeen || dropped > 0;
    }

    public List<Diagnostic> sorted() {
        List<Diagnostic> result = new ArrayList<>(entries);
        result.sort(ORDER);
        if (dropped > 0) {
            result.add(Diagnostic.error("DIAGNOSTICS_TRUNCATED",
                    dropped + " further diagnostics were not recorded (limit " + max + ")", null));
        }
        return List.copyOf(result);
    }
}
