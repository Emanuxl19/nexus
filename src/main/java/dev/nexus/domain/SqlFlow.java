package dev.nexus.domain;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * A string that reaches the SQL argument of a database call and is derived from a method parameter or from an
 * input-reading API, found by data flow inside one method.
 *
 * @param construction   how the string is built: {@code CONCATENATION} when pieces are joined, {@code DIRECT} when
 *                       the untrusted value is passed on unchanged
 * @param fragments      constant pieces seen on the way (raw; the analysis redacts them before export)
 * @param instructionOrdinal zero-based index of the call within the method, as in {@link CallSite}
 * @param family         what kind of call the value reaches: {@link #SQL}, {@link #PATH}, {@link #SSRF} or {@link #COMMAND}
 * @param viaHelper      true when the call is to a method of the artifact whose parameter reaches a database call,
 *                       so the reported call is that method and not the database call itself
 */
public record SqlFlow(
        MethodId method,
        int instructionOrdinal,
        Integer sourceLine,
        String sinkOwner,
        String sinkName,
        String construction,
        List<FlowSource> sources,
        List<String> fragments,
        boolean viaHelper,
        String family) {

    public static final String SQL = "SQL";
    public static final String PATH = "PATH";
    public static final String SSRF = "SSRF";
    public static final String COMMAND = "COMMAND";
    public static final String CONCATENATION = "CONCATENATION";
    public static final String DIRECT = "DIRECT";

    /** A flow to a database call. */
    public SqlFlow(MethodId method, int instructionOrdinal, Integer sourceLine, String sinkOwner, String sinkName,
            String construction, List<FlowSource> sources, List<String> fragments, boolean viaHelper) {
        this(method, instructionOrdinal, sourceLine, sinkOwner, sinkName, construction, sources, fragments,
                viaHelper, SQL);
    }

    /** Copies every collection so that the record cannot be changed through the caller's reference. */
    public SqlFlow {
        sources = Collections.unmodifiableList(new ArrayList<>(sources));
        fragments = Collections.unmodifiableList(new ArrayList<>(fragments));
    }

    /** Where an untrusted value enters: a parameter of the analysed method or the result of an input API. */
    public record FlowSource(String kind, String detail) {

        public static final String PARAMETER = "PARAMETER";
        public static final String INPUT_API = "INPUT_API";
        public static final String ENVIRONMENT = "ENVIRONMENT";
        public static final String DATABASE = "DATABASE";
    }
}
