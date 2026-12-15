package io.unieats.order;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import feign.FeignException;
import io.unieats.common.Actor;
import io.unieats.order.wxpay.WechatPay;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import static io.unieats.order.Contracts.*;
import static io.unieats.order.OrderErrors.*;

@Service
class OrderLifecycle {
    static final long PAY_WINDOW = Duration.ofMinutes(15).toMillis();
    static final long DELIVERY_WINDOW = Duration.ofHours(2).toMillis();
    static final Set<String> STATES = Set.of("PROCESSING", "PENDING_PAYMENT", "PAID", "ACCEPTED", "DELIVERING",
            "COMPLETED", "CANCELLED");
    private final OrdersDb store;
    private final MenuClient menu;
    private final UserClient users;
    private final Basket basket;
    private final TransactionTemplate tx;
    private final ObjectMapper json;
    private final WechatPay wechat;
    private final boolean demo;
    private final Fees fees;
    private final double campusLat, campusLon, radiusKm;

    OrderLifecycle(OrdersDb store, MenuClient menu, UserClient users, Basket basket, TransactionTemplate tx,
            ObjectMapper json, WechatPay wechat, @Value("${unieats.demo-pay}") boolean demo,
            @Value("${unieats.delivery-latitude}") double campusLat,
            @Value("${unieats.delivery-longitude}") double campusLon,
            @Value("${unieats.delivery-radius-km}") double radiusKm,
            @Value("${unieats.packaging-fee-cents}") long packagingFee,
            @Value("${unieats.delivery-fee-cents}") long deliveryFee) {
        this.fees = new Fees(packagingFee, deliveryFee);
        this.store = store;
        this.menu = menu;
        this.users = users;
        this.basket = basket;
        this.tx = tx;
        this.json = json;
        this.wechat = wechat;
        this.demo = demo;
        this.campusLat = campusLat;
        this.campusLon = campusLon;
        this.radiusKm = radiusKm;
    }

    Fees fees() {
        return fees;
    }

    Map<String, Object> checkout(long user, Checkout raw) {
        String note = raw.note() == null ? "" : raw.note().strip();
        if (raw.addressId() < 1 || raw.requestId() == null || !raw.requestId().matches("[A-Za-z0-9_-]{1,80}")
                || note.length() > 300)
            throw bad("请检查收货地址、请求编号和订单备注");
        int utensils = raw.utensils() == null ? 0 : raw.utensils();
        if (utensils < 0 || utensils > 20)
            throw bad("餐具数量应在 0 到 20 之间");
        if (raw.deliveryAt() != null && (raw.deliveryAt().isBefore(Instant.EPOCH)
                || raw.deliveryAt().isAfter(Instant.now().plus(Duration.ofDays(7)))))
            throw bad("预约送达时间应在未来七天内");
        Checkout input = new Checkout(raw.addressId(), raw.requestId(), note, utensils, raw.deliveryAt(),
                raw.expectedPackagingFeeCents(), raw.expectedDeliveryFeeCents());
        Optional<Header> prior = store.byRequest(user, input.requestId());
        String id;
        if (prior.isPresent()) {
            id = sameSubmission(prior.get(), input);
        } else {
            Address address;
            try {
                address = users.address(user, input.addressId());
            } catch (FeignException e) {
                throw remote(e, "收货地址");
            }
            if (address == null || address.id() != input.addressId() || address.latitude() == null
                    || address.longitude() == null || !inRange(address.latitude(), address.longitude()))
                throw bad("收货地址超出当前校区配送范围或缺少坐标");
            id = tx.execute(status -> {
                store.lockCart(user);
                Optional<Header> concurrent = store.byRequest(user, input.requestId());
                if (concurrent.isPresent())
                    return sameSubmission(concurrent.get(), input);
                List<CartLine> cart = store.cart(user);
                if (cart.isEmpty())
                    throw bad("购物车为空");
                if (input.deliveryAt() != null && !input.deliveryAt().isAfter(Instant.now()))
                    throw bad("预约送达时间必须晚于当前时间");
                fees.confirm(input);
                return store.create(user, input, address, cart, fees);
            });
        }
        finishReservation(id);
        return detail(store.find(id, false));
    }

    private String sameSubmission(Header order, Checkout input) {
        Delivery saved = store.delivery(order);
        saved.fees().confirm(input);
        long slot = input.deliveryAt() == null ? 0 : input.deliveryAt().toEpochMilli();
        if (order.addressId() != input.addressId() || !order.note().equals(input.note())
                || saved.utensils() != input.utensils() || saved.slotMs() != slot)
            throw conflict("同一请求编号不可用于不同的下单信息");
        return order.id();
    }

    private boolean inRange(double lat, double lon) {
        if (!Double.isFinite(lat) || !Double.isFinite(lon) || Math.abs(lat) > 90 || Math.abs(lon) > 180)
            return false;
        double sinLat = Math.sin(Math.toRadians(lat - campusLat) / 2);
        double sinLon = Math.sin(Math.toRadians(lon - campusLon) / 2);
        double chord = sinLat * sinLat
                + Math.cos(Math.toRadians(lat)) * Math.cos(Math.toRadians(campusLat)) * sinLon * sinLon;
        return 2 * 6371 * Math.asin(Math.sqrt(Math.min(1, chord))) <= radiusKm;
    }

    void finishReservation(String id) {
        Header order = store.find(id, false);
        if (!order.status().equals("PROCESSING"))
            return;
        List<ReserveLine> lines = store.lines(id).stream()
                .map(l -> new ReserveLine(l.itemId(), l.quantity(), l.flavor(), l.priceCents())).toList();
        try {
            long merchandise = store.delivery(order).merchandiseCents();
            Reserved result = menu.reserve(id, new Reservation(order.shopId(), lines, merchandise));
            if (!id.equals(result.orderId()) || merchandise != result.totalCents()
                    || order.shopId() != result.shopId()) {
                failReservation(id, "菜品价格已变更，请重新下单");
                return;
            }
            store.jdbc().update(
                    "UPDATE food_order SET status='PENDING_PAYMENT',updated_ms=? WHERE id=? AND status='PROCESSING'",
                    System.currentTimeMillis(), id);
        } catch (FeignException ex) {
            if (permanent(ex))
                failReservation(id, "库存不足、菜品已停售或价格已变更，请重新选择");
            else
                store.jdbc().update("UPDATE food_order SET next_reserve_ms=? WHERE id=?",
                        System.currentTimeMillis() + 5000, id);
        }
    }

    private void failReservation(String id, String reason) {
        tx.executeWithoutResult(status -> {
            Header order = store.find(id, true);
            if (order.status().equals("PROCESSING"))
                cancel(order, reason);
        });
    }

    Header visible(String id, Actor actor, boolean lock) {
        Header order = store.find(id, lock);
        boolean owns = "STUDENT".equals(actor.role()) && actor.id() == order.userId();
        boolean manages = "MERCHANT".equals(actor.role()) && actor.shopId() == order.shopId();
        if (!owns && !manages)
            throw missing("订单不存在");
        return order;
    }

    Map<String, Object> detail(Header o) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("id", o.id());
        result.put("status", o.status());
        result.put("shopId", o.shopId());
        result.put("userId", o.userId());
        result.put("totalCents", o.totalCents());
        result.put("createdAt", Instant.ofEpochMilli(o.createdMs()).toString());
        result.put("updatedAt", Instant.ofEpochMilli(o.updatedMs()).toString());
        result.put("note", o.note());
        result.put("reason", o.reason());
        result.put("address", Map.of("id", o.addressId(), "name", o.recipient(), "phone", o.phone(), "detail",
                o.deliveryAddress()));
        Delivery delivery = store.delivery(o);
        result.put("merchandiseCents", delivery.merchandiseCents());
        result.put("packagingFeeCents", delivery.fees().packagingFeeCents());
        result.put("deliveryFeeCents", delivery.fees().deliveryFeeCents());
        result.put("utensils", delivery.utensils());
        result.put("deliveryAt", delivery.slotMs() == 0 ? null : Instant.ofEpochMilli(delivery.slotMs()).toString());
        result.put("paymentMethod", o.paymentMethod());
        result.put("refundStatus",
                store.jdbc().queryForObject("SELECT refund_status FROM food_order WHERE id=?", String.class, o.id()));
        result.put("lines", store.lines(o.id()));
        return result;
    }

    Object action(String id, Actor actor, String action, String reason) {
        String message = reason == null ? "" : reason.strip();
        if (message.length() > 300)
            throw bad("原因最多 300 个字符");
        if (action.equals("reorder")) {
            Actor.require("STUDENT");
            return basket.reorder(actor.id(), visible(id, actor, false));
        }
        return tx.execute(status -> {
            Header order = visible(id, actor, true);
            if ("STUDENT".equals(actor.role()))
                studentAction(order, action, message);
            else
                merchantAction(order, action, message);
            return detail(store.find(id, false));
        });
    }

    private void studentAction(Header o, String action, String reason) {
        switch (action) {
        case "pay" -> {
            if (!demo)
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "体验支付未启用");
            if ("DEMO".equals(o.paymentMethod()) && !Set.of("PENDING_PAYMENT", "CANCELLED").contains(o.status()))
                return;
            ensure(o, "PENDING_PAYMENT");
            if (!o.paymentMethod().isEmpty() || expired(o))
                throw conflict("订单不可使用体验支付");
            recordPaid(o, "DEMO", "demo-" + o.id());
        }
        case "cancel" -> {
            if (o.status().equals("CANCELLED"))
                return;
            ensure(o, "PROCESSING", "PENDING_PAYMENT", "PAID");
            cancel(o, reason.isEmpty() ? "顾客取消" : reason);
        }
        case "remind" -> {
            ensure(o, "PAID", "ACCEPTED", "DELIVERING");
            long now = System.currentTimeMillis();
            if (now - o.reminderMs() < 60_000)
                throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "请稍后再催单");
            store.jdbc().update("UPDATE food_order SET reminder_ms=? WHERE id=?", now, o.id());
            notify(o, "REMINDER", o.status(), true, false);
        }
        default -> throw bad("学生端不支持该订单操作");
        }
    }

    private void merchantAction(Header o, String action, String reason) {
        switch (action) {
        case "accept" -> advance(o, "PAID", "ACCEPTED");
        case "dispatch" -> advance(o, "ACCEPTED", "DELIVERING");
        case "complete" -> advance(o, "DELIVERING", "COMPLETED");
        case "reject", "cancel" -> {
            if (o.status().equals("CANCELLED"))
                return;
            if ("reject".equals(action))
                ensure(o, "PAID");
            else
                ensure(o, "PAID", "ACCEPTED");
            cancel(o, reason.isEmpty() ? "商家取消" : reason);
        }
        default -> throw bad("商家端不支持该订单操作");
        }
    }

    private void advance(Header o, String from, String next) {
        if (next.equals(o.status()))
            return;
        ensure(o, from);
        updateStatus(o.id(), next, "");
        notify(o, "STATUS", next, false, true);
    }

    private static void ensure(Header o, String... allowed) {
        if (!Arrays.asList(allowed).contains(o.status()))
            throw conflict("订单当前状态不允许此操作");
    }

    private static boolean expired(Header o) {
        return System.currentTimeMillis() - o.createdMs() >= PAY_WINDOW;
    }

    Map<String, String> prepay(String id, Actor actor) {
        if (demo)
            throw conflict("请使用当前环境的体验支付");
        Header o = tx.execute(t -> {
            Header row = visible(id, actor, true);
            ensure(row, "PENDING_PAYMENT");
            if (expired(row))
                throw conflict("支付已超时");
            store.jdbc().update("UPDATE food_order SET payment_method='WECHAT_PENDING' WHERE id=?", id);
            return row;
        });
        return wechat.prepay(id, o.userId(), o.totalCents());
    }

    void providerPaid(String id, long amount, String reference) {
        tx.executeWithoutResult(t -> {
            Header o = store.find(id, true);
            if (amount != o.totalCents() || reference == null || reference.isBlank())
                throw conflict("支付金额或流水号不匹配");
            if ("WECHAT".equals(o.paymentMethod())) {
                String saved = store.jdbc().queryForObject("SELECT payment_reference FROM food_order WHERE id=?",
                        String.class, id);
                if (!reference.equals(saved))
                    throw conflict("支付流水冲突");
                return;
            }
            if (!"WECHAT_PENDING".equals(o.paymentMethod()))
                throw conflict("该订单尚未发起微信支付");
            ensure(o, "PENDING_PAYMENT", "CANCELLED");
            if (o.status().equals("CANCELLED")) {
                store.jdbc().update("UPDATE food_order SET payment_method='WECHAT',payment_reference=? WHERE id=?",
                        reference, id);
                queueRefund(id);
            } else
                recordPaid(o, "WECHAT", reference);
        });
    }

    private void recordPaid(Header o, String method, String reference) {
        store.jdbc().update("UPDATE food_order SET payment_method=?,payment_reference=? WHERE id=?", method,
                reference, o.id());
        updateStatus(o.id(), "PAID", "");
        notify(o, "NEW_ORDER", "PAID", true, true);
    }

    void expire(String id) {
        tx.executeWithoutResult(t -> {
            Header o = store.find(id, true);
            if (Set.of("PROCESSING", "PENDING_PAYMENT").contains(o.status()) && expired(o))
                cancel(o, "支付超时");
            else if (o.status().equals("DELIVERING") && System.currentTimeMillis() - o.updatedMs() >= DELIVERY_WINDOW)
                advance(o, "DELIVERING", "COMPLETED");
        });
    }

    private void cancel(Header o, String reason) {
        updateStatus(o.id(), "CANCELLED", reason);
        store.enqueue(OrdersDb.uuid(), o.id(), "RELEASE", "{}");
        if ("WECHAT".equals(o.paymentMethod()))
            queueRefund(o.id());
        if ("DEMO".equals(o.paymentMethod()))
            store.jdbc().update("UPDATE food_order SET refund_status='SUCCEEDED' WHERE id=?", o.id());
        notify(o, "STATUS", "CANCELLED", !Set.of("PROCESSING", "PENDING_PAYMENT").contains(o.status()), true);
    }

    private void queueRefund(String id) {
        store.jdbc().update("UPDATE food_order SET refund_status='PENDING' WHERE id=?", id);
        store.enqueue(OrdersDb.uuid(), id, "REFUND", "{}");
    }

    private void updateStatus(String id, String status, String reason) {
        store.jdbc().update("UPDATE food_order SET status=?,reason=?,updated_ms=? WHERE id=?", status, reason,
                System.currentTimeMillis(), id);
    }

    private void notify(Header o, String kind, String status, boolean merchant, boolean student) {
        String event = OrdersDb.uuid();
        try {
            Notice notice = new Notice(event, o.shopId(), o.userId(), o.id(), kind, status, merchant, student);
            store.enqueue(event, o.id(), "NOTICE", json.writeValueAsString(notice));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }
}
