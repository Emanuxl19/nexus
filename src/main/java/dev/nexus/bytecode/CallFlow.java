package dev.nexus.bytecode;

import dev.nexus.domain.MethodId;
import dev.nexus.domain.SqlFlow.FlowSource;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * An argument of a call to another method that is derived from a parameter of the caller or from an external source.
 * It becomes a finding only if the callee is later found to pass that argument to a database call.
 *
 * @param calleeKey    dotted owner, name and descriptor of the called method
 * @param argIndex     zero-based index among the declared arguments of the callee
 * @param callerParams declared-parameter indexes of the caller that reach the argument
 */
record CallFlow(
        MethodId caller,
        int instructionOrdinal,
        Integer sourceLine,
        String calleeKey,
        String calleeOwner,
        String calleeName,
        int argIndex,
        Set<Integer> callerParams,
        List<FlowSource> sources,
        boolean concatenation,
        List<String> fragments) {

    CallFlow {
        callerParams = Collections.unmodifiableSet(new TreeSet<>(callerParams));
        sources = List.copyOf(sources);
        fragments = List.copyOf(fragments);
    }

    String callerKey() {
        return caller.className() + "." + caller.name() + caller.descriptor();
    }
}
