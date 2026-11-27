package dev.nexus.domain;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Bootstrap method of an invokedynamic site. Only method-handle arguments are kept; constant arguments such as
 * string-concatenation recipes are dropped on purpose.
 */
public record Bootstrap(String owner, String name, String descriptor, List<String> methodHandles) {

    /** Copies every collection so that the record cannot be changed through the caller's reference. */
    public Bootstrap {
        methodHandles = Collections.unmodifiableList(new ArrayList<>(methodHandles));
    }
}
