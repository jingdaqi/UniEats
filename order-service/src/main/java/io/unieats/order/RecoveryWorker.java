package io.unieats.order;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.unieats.order.wxpay.WechatPay;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import static io.unieats.order.Contracts.*;

@Component
class RecoveryWorker {
    private static final Logger log = LoggerFactory.getLogger(RecoveryWorker.class);

    record Job(String id, String orderId, String kind, String payload, int attempts, long due) {
    }

    private final OrdersDb store;
    private final OrderLifecycle orders;
    private final NoticeClient notices;
    private final MenuClient menu;
    private final WechatPay pay;
    private final ObjectMapper json;
    private final TransactionTemplate tx;

    RecoveryWorker(OrdersDb store, OrderLifecycle orders, NoticeClient notices, MenuClient menu, WechatPay pay,
            ObjectMapper json, TransactionTemplate tx) {
        this.store = store;
        this.orders = orders;
        this.notices = notices;
        this.menu = menu;
        this.pay = pay;
        this.json = json;
        this.tx = tx;
    }

    @Scheduled(fixedDelayString = "${unieats.work-interval:1500}", initialDelayString = "${unieats.work-delay:1500}")
    void recover() {
        long now = System.currentTimeMillis();
        List<String> stale = store.jdbc().queryForList("""
                SELECT id FROM food_order WHERE (status IN ('PROCESSING','PENDING_PAYMENT') AND created_ms<=?)
                OR (status='DELIVERING' AND updated_ms<=?) ORDER BY created_ms LIMIT 100
                """, String.class, now - OrderLifecycle.PAY_WINDOW, now - OrderLifecycle.DELIVERY_WINDOW);
        for (String id : stale)
            orders.expire(id);

        List<String> pending = store.jdbc().queryForList("""
                SELECT id FROM food_order WHERE status='PROCESSING' AND next_reserve_ms<=?
                ORDER BY next_reserve_ms,created_ms LIMIT 20
                """, String.class, now);
        for (String id : pending)
            orders.finishReservation(id);

        List<Job> jobs = store.jdbc().query("""
                SELECT e.event_id,e.order_id,e.kind,e.payload,e.attempts,e.available_ms FROM order_outbox e
                WHERE e.available_ms<=? AND (e.kind<>'NOTICE' OR NOT EXISTS
                  (SELECT 1 FROM order_outbox p WHERE p.order_id=e.order_id AND p.kind='NOTICE' AND p.seq<e.seq))
                ORDER BY e.available_ms,e.seq LIMIT 40
                """, (r, i) -> new Job(r.getString(1), r.getString(2), r.getString(3), r.getString(4), r.getInt(5),
                r.getLong(6)), now);
        for (Job job : jobs)
            deliver(job);
    }

    private void deliver(Job j) {
        long lease = System.currentTimeMillis() + 30_000;
        int claimed = store.jdbc().update(
                "UPDATE order_outbox SET available_ms=? WHERE event_id=? AND available_ms=?", lease, j.id(), j.due());
        if (claimed == 0)
            return;
        try {
            switch (j.kind()) {
            case "RELEASE" -> menu.release(j.orderId());
            case "NOTICE" -> notices.send(json.readValue(j.payload(), Notice.class));
            case "REFUND" -> pay.refund(j.orderId(), store.find(j.orderId(), false).totalCents());
            default -> throw new IllegalStateException("unknown outbox kind " + j.kind());
            }
            tx.executeWithoutResult(t -> {
                if (j.kind().equals("REFUND"))
                    store.jdbc().update("UPDATE food_order SET refund_status='SUCCEEDED' WHERE id=?", j.orderId());
                store.jdbc().update("DELETE FROM order_outbox WHERE event_id=? AND available_ms=?", j.id(), lease);
            });
        } catch (Exception e) {
            long backoff = Math.min(60_000, 1000L << Math.min(6, j.attempts()));
            store.jdbc().update(
                    "UPDATE order_outbox SET attempts=attempts+1,available_ms=? WHERE event_id=? AND available_ms=?",
                    System.currentTimeMillis() + backoff, j.id(), lease);
            log.warn("Retrying {} event {} after attempt {} ({})", j.kind(), j.id(), j.attempts() + 1,
                    e.getClass().getSimpleName());
        }
    }
}
