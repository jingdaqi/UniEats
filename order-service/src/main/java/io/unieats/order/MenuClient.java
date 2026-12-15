package io.unieats.order;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.*;
import static io.unieats.order.Contracts.*;

@FeignClient(name = "menu", url = "${unieats.menu-url}")
public interface MenuClient {
    @GetMapping("/internal/menu/items/{id}")
    MenuItem item(@PathVariable("id") long id);

    @PostMapping("/internal/menu/reservations/{id}")
    Reserved reserve(@PathVariable("id") String id, @RequestBody Reservation reservation);

    @PostMapping("/internal/menu/reservations/{id}/release")
    void release(@PathVariable("id") String id);
}
