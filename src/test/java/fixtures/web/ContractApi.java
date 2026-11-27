package fixtures.web;

import org.springframework.web.bind.annotation.GetMapping;

public interface ContractApi {

    @GetMapping("/contract")
    String contract();
}
