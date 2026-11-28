package dev.nexus.bytecode;

import java.util.Collections;
import java.util.Set;
import java.util.TreeSet;

/**
 * What a method that returns a string passes on to its caller: the declared-parameter indexes (zero-based, receiver
 * excluded) whose value can reach the result, and whether the result can come from an input-reading API.
 */
public record ReturnSummary(Set<Integer> params, boolean input) {

    public ReturnSummary {
        params = Collections.unmodifiableSet(new TreeSet<>(params));
    }
}
