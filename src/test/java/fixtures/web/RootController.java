package fixtures.web;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class RootController {

    @GetMapping
    public String health() {
        return "ok";
    }

    @GetMapping("${app.status-path}")
    public String status() {
        return "status";
    }
}
