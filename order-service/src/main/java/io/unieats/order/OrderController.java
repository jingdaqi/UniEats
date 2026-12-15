package io.unieats.order;

import io.unieats.common.Actor;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import java.time.Instant;
import java.util.*;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import static io.unieats.order.Contracts.*;
import static io.unieats.order.OrderErrors.*;

@RestController
@RequestMapping("/api/orders")
class OrderController {
    private final OrderLifecycle orders;
    private final OrdersDb store;
    private final Basket basket;
    private final Reports reports;
    private final OrderQueries queries;

    OrderController(OrderLifecycle orders, OrdersDb store, Basket basket, Reports reports, OrderQueries queries) {
        this.orders = orders;
        this.store = store;
        this.basket = basket;
        this.reports = reports;
        this.queries = queries;
    }

    @GetMapping("/fees")
    Fees fees() {
        Actor.require("STUDENT");
        return orders.fees();
    }

    @GetMapping("/cart")
    List<CartLine> cart() {
        return store.cart(Actor.require("STUDENT").id());
    }

    @PutMapping("/cart")
    List<CartLine> set(@RequestBody CartInput input) {
        return basket.set(Actor.require("STUDENT").id(), input);
    }

    @DeleteMapping("/cart")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void clear() {
        basket.clear(Actor.require("STUDENT").id());
    }

    @PostMapping("/checkout")
    Map<String, Object> checkout(@RequestBody Checkout input) {
        return orders.checkout(Actor.require("STUDENT").id(), input);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    @GetMapping({ "", "/" })
    Object list(@RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String status, @RequestParam(required = false) String keyword) {
        if (page < 1 || size < 1 || size > 100)
            throw bad("分页参数无效");
        if (status != null && status.isBlank())
            status = null;
        if (status != null && !OrderLifecycle.STATES.contains(status))
            throw bad("订单状态无效");
        if (keyword != null && keyword.isBlank())
            keyword = null;
        if (keyword != null && keyword.length() > 80)
            throw bad("请输入订单号或联系电话");
        Actor actor = Actor.current();
        boolean merchant = "MERCHANT".equals(actor.role());
        if (!merchant)
            Actor.require("STUDENT");
        long owner = merchant ? actor.shopId() : actor.id();
        var rows = queries.list(merchant, owner, status, keyword, size, (long) (page - 1) * size).stream()
                .map(r -> Map.of("id", r.id(), "shopId", r.shopId(), "userId", r.userId(), "totalCents",
                        r.totalCents(), "status", r.status(), "createdAt",
                        Instant.ofEpochMilli(r.createdMs()).toString()))
                .toList();
        return Map.of("items", rows, "total", queries.count(merchant, owner, status, keyword), "page", page, "size",
                size);
    }

    @GetMapping("/{id}")
    Map<String, Object> get(@PathVariable String id) {
        return orders.detail(orders.visible(id, Actor.current(), false));
    }

    @PostMapping("/{id}/actions/{action}")
    Object action(@PathVariable String id, @PathVariable String action, @RequestBody(required = false) Action body) {
        return orders.action(id, Actor.current(), action, body == null ? "" : body.reason());
    }

    @PostMapping("/{id}/wechat-pay")
    Map<String, String> prepay(@PathVariable String id) {
        return orders.prepay(id, Actor.require("STUDENT"));
    }

    @GetMapping("/reports")
    Reports.Report report(@RequestParam(defaultValue = "30") int days) {
        return reports.forShop(Actor.require("MERCHANT").shopId(), days);
    }

    @GetMapping("/reports/export")
    ResponseEntity<byte[]> export(@RequestParam(defaultValue = "30") int days,
            @RequestParam(defaultValue = "zh") String lang) {
        byte[] file = ExcelReport.render(report(days), "en".equalsIgnoreCase(lang));
        return ResponseEntity.ok()
                .contentType(
                        MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=unieats-report.xlsx").body(file);
    }
}
