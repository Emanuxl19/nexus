package fixtures.web;

import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/orders")
public class OrderController {

    @GetMapping("/{id}")
    public String find(String id) {
        return id;
    }

    @PostMapping
    public String create(String body) {
        return body;
    }

    @RequestMapping(path = {"/search", "/query"}, method = {RequestMethod.GET, RequestMethod.POST},
            produces = "application/json", params = "q")
    public String search(String q) {
        return q;
    }

    @RequestMapping("/any")
    public String any() {
        return "any";
    }

    @DeleteMapping(path = "/{id}", headers = "X-Confirm=yes")
    public void delete(String id) {
    }

    @PutMapping(value = "/{id}", consumes = "application/json")
    public String update(String id, String body) {
        return body;
    }

    public String notMapped() {
        return "plain";
    }
}
