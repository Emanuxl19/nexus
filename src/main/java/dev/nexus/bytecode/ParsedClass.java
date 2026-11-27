package dev.nexus.bytecode;

import dev.nexus.domain.CallSite;
import dev.nexus.domain.ClassInfo;
import dev.nexus.domain.StringConstant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public record ParsedClass(ClassInfo info, List<CallSite> callSites, List<StringConstant> strings) {

    /** Copies every collection so that the record cannot be changed through the caller's reference. */
    public ParsedClass {
        callSites = Collections.unmodifiableList(new ArrayList<>(callSites));
        strings = Collections.unmodifiableList(new ArrayList<>(strings));
    }
}
