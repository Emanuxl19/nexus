package fixtures.web;

import org.springframework.web.bind.annotation.RestController;

/** One method per kind of composed annotation: with an attribute Spring ignores and with an aliased one. */
@RestController
@VersionOne
public class ComposedController {

    @AuditedGet(route = "/ignored-by-spring")
    public String audited() {
        return "audited";
    }

    @AliasedGet(route = "/aliased")
    public String aliased() {
        return "aliased";
    }
}
