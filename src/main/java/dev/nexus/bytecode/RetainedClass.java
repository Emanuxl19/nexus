package dev.nexus.bytecode;

import java.util.Map;

/**
 * The bytes of a class whose SQL data flow is analysed after every class has been read, so that return summaries of
 * methods in other classes are available. The bytes are copied in and never handed out.
 */
public final class RetainedClass {

    private final byte[] bytes;
    private final String entry;

    RetainedClass(byte[] bytes, String entry) {
        this.bytes = bytes.clone();
        this.entry = entry;
    }

    SqlFlowScanner.Resummary resummarize(Map<String, ReturnSummary> known, java.util.Set<String> changed) {
        return new SqlFlowScanner().resummarize(bytes, known, changed);
    }

    SqlFlowScanner.Result scan(Map<String, ReturnSummary> summaries) {
        return new SqlFlowScanner().scan(bytes, entry, summaries);
    }
}
