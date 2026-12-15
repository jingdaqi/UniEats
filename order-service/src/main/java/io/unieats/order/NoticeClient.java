package io.unieats.order;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.*;
import static io.unieats.order.Contracts.*;

@FeignClient(name = "notifications", url = "${unieats.notification-url}")
public interface NoticeClient {
    @PostMapping("/internal/notifications")
    void send(@RequestBody Notice notice);
}
