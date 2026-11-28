package dev.nexus.domain;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** The differences found in one class that both artifacts define exactly once. */
public record ClassChange(String name, List<MemberChange> changes) {

    /** Copies the list so that the record cannot be changed through the caller's reference. */
    public ClassChange {
        changes = Collections.unmodifiableList(new ArrayList<>(changes));
    }
}
