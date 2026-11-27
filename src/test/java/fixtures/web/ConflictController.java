package fixtures.web;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ConflictController {

    @GetMapping(value = "/by-value", path = "/by-path")
    public String conflicting() {
        return "conflict";
    }

    @AuditedGet(route = "/audited")
    public String audited() {
        return "audited";
    }
}
