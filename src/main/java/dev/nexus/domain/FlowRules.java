package dev.nexus.domain;

import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

/**
 * Entries, destinations and propagators that the user declares for the SQL data-flow analysis, in addition to the
 * built-in tables. Pure data: owners are stored in internal form ({@code a/b/C}) and every name is validated, because
 * the rules come from a file that is not trusted.
 *
 * @param fingerprint SHA-256 of the file the rules were read from, or null when built in code
 */
public record FlowRules(List<InputRule> inputs, List<SinkRule> sinks, List<PropagatorRule> propagators,
        String fingerprint) {

    public static final int MAX_RULES = 500;
    private static final Pattern METHOD = Pattern.compile("[A-Za-z_$][A-Za-z0-9_$]*");
    private static final Set<String> KINDS = Set.of(SqlFlow.FlowSource.INPUT_API, SqlFlow.FlowSource.ENVIRONMENT,
            SqlFlow.FlowSource.DATABASE);

    public FlowRules {
        inputs = List.copyOf(inputs);
        sinks = List.copyOf(sinks);
        propagators = List.copyOf(propagators);
        if (inputs.size() + sinks.size() + propagators.size() > MAX_RULES) {
            throw new IllegalArgumentException("more than " + MAX_RULES + " rules");
        }
    }

    public static FlowRules none() {
        return new FlowRules(List.of(), List.of(), List.of(), null);
    }

    public boolean isEmpty() {
        return inputs.isEmpty() && sinks.isEmpty() && propagators.isEmpty();
    }

    public int count() {
        return inputs.size() + sinks.size() + propagators.size();
    }

    /** The value returned by these methods is not trusted. */
    public record InputRule(String owner, Set<String> methods, String kind) {

        public InputRule {
            owner = checkOwner(owner);
            methods = java.util.Collections.unmodifiableSet(new TreeSet<>(checkMethods(methods)));
            if (kind == null || !KINDS.contains(kind)) {
                throw new IllegalArgumentException("kind must be one of " + new TreeSet<>(KINDS));
            }
        }
    }

    /** These methods pass a text argument to a database; {@code argument} is its declared index, or null for the first String. */
    public record SinkRule(String owner, Set<String> methods, Integer argument) {

        public SinkRule {
            owner = checkOwner(owner);
            methods = java.util.Collections.unmodifiableSet(new TreeSet<>(checkMethods(methods)));
            if (argument != null && (argument < 0 || argument > 254)) {
                throw new IllegalArgumentException("argument must be between 0 and 254");
            }
        }
    }

    /** What goes into these methods comes out in the result (decoders, converters). */
    public record PropagatorRule(String owner, Set<String> methods) {

        public PropagatorRule {
            owner = checkOwner(owner);
            methods = java.util.Collections.unmodifiableSet(new TreeSet<>(checkMethods(methods)));
        }
    }

    private static String checkOwner(String value) {
        if (value == null || value.length() > 300 || !validOwner(value)) {
            throw new IllegalArgumentException("invalid class name");
        }
        return value.replace('.', '/');
    }

    private static Set<String> checkMethods(Set<String> values) {
        if (values == null || values.isEmpty() || values.size() > 100) {
            throw new IllegalArgumentException("a rule needs between 1 and 100 method names");
        }
        Set<String> checked = new TreeSet<>();
        for (String name : values) {
            if (name == null || name.length() > 200 || !METHOD.matcher(name).matches()) {
                throw new IllegalArgumentException("invalid method name");
            }
            checked.add(name);
        }
        return java.util.Collections.unmodifiableSet(checked);
    }

    /** Names separated by dots or slashes, each a Java identifier; checked piece by piece, with no backtracking. */
    private static boolean validOwner(String value) {
        int start = 0;
        for (int i = 0; i <= value.length(); i++) {
            if (i == value.length() || value.charAt(i) == '.' || value.charAt(i) == '/') {
                if (!METHOD.matcher(value.substring(start, i)).matches()) {
                    return false;
                }
                start = i + 1;
            }
        }
        return true;
    }
}
