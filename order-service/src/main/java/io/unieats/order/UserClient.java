package io.unieats.order;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.*;
import static io.unieats.order.Contracts.*;

@FeignClient(name = "users", url = "${unieats.user-url}")
public interface UserClient {
    @GetMapping("/internal/users/{user}/addresses/{address}")
    Address address(@PathVariable("user") long user, @PathVariable("address") long address);
}
