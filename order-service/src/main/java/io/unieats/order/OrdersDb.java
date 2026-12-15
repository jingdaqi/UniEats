package io.unieats.order;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import static io.unieats.order.Contracts.*;

@Repository
class OrdersDb {
    private final JdbcTemplate db;

    JdbcTemplate jdbc() {
        return db;
    }

    OrdersDb(JdbcTemplate db) {
        this.db = db;
    }

    void lockCart(long user) {
        db.update("INSERT INTO cart_owner(user_id) VALUES (?) ON DUPLICATE KEY UPDATE user_id=VALUES(user_id)", user);
        db.queryForObject("SELECT user_id FROM cart_owner WHERE user_id=? FOR UPDATE", Long.class, user);
    }

    List<CartLine> cart(long user) {
        return db.query("""
                SELECT item_id,shop_id,item_name,price_cents,quantity,flavor FROM cart_line
                WHERE user_id=? ORDER BY item_id,flavor
                """, (rs, i) -> new CartLine(rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getLong(4),
                rs.getInt(5), rs.getString(6)), user);
    }

    void replaceLine(long user, CartLine line) {
        if (line.quantity() == 0) {
            db.update("DELETE FROM cart_line WHERE user_id=? AND item_id=? AND flavor=?", user, line.itemId(),
                    line.flavor());
            return;
        }
        db.update("""
                INSERT INTO cart_line(user_id,item_id,shop_id,item_name,price_cents,quantity,flavor)
                VALUES(?,?,?,?,?,?,?) ON DUPLICATE KEY UPDATE
                  item_name=VALUES(item_name),price_cents=VALUES(price_cents),quantity=VALUES(quantity)
                """, user, line.itemId(), line.shopId(), line.name(), line.priceCents(), line.quantity(),
                line.flavor());
    }

    Optional<Header> byRequest(long user, String request) {
        return db.query("SELECT * FROM food_order WHERE user_id=? AND request_id=?", OrdersDb::header, user, request)
                .stream().findFirst();
    }

    Header find(String id, boolean lock) {
        return db.query("SELECT * FROM food_order WHERE id=?" + (lock ? " FOR UPDATE" : ""), OrdersDb::header, id)
                .stream().findFirst().orElseThrow(() -> OrderErrors.missing("订单不存在"));
    }

    List<Line> lines(String id) {
        return db.query(
                """
                        SELECT item_id,item_name,price_cents,quantity,flavor FROM order_item WHERE order_id=? ORDER BY item_id,flavor
                        """,
                (r, i) -> new Line(r.getLong(1), r.getString(2), r.getLong(3), r.getInt(4), r.getString(5)), id);
    }

    Delivery delivery(Header row) {
        return db
                .query("""
                        SELECT merchandise_cents,packaging_cents,delivery_cents,utensils,slot_ms FROM order_delivery WHERE order_id=?
                        """,
                        (r, i) -> new Delivery(r.getLong(1), new Fees(r.getLong(2), r.getLong(3)), r.getInt(4),
                                r.getLong(5)),
                        row.id())
                .stream().findFirst().orElseGet(() -> new Delivery(row.totalCents(), new Fees(0, 0), 0, 0));
    }

    String create(long user, Checkout input, Address address, List<CartLine> cart, Fees fees) {
        String id = uuid();
        long now = System.currentTimeMillis();
        long merchandise = cart.stream().mapToLong(line -> Math.multiplyExact(line.priceCents(), line.quantity()))
                .sum();
        long total = Math.addExact(merchandise, fees.packagingFeeCents() + fees.deliveryFeeCents());
        if (total < 1 || total > Integer.MAX_VALUE)
            throw OrderErrors.bad("订单应付金额须在 0.01 至 21,474,836.47 元之间");
        db.update(
                """
                        INSERT INTO food_order(id,user_id,shop_id,request_id,address_id,recipient,phone,delivery_address,note,total_cents,status,created_ms,updated_ms)
                        VALUES(?,?,?,?,?,?,?,?,?,?,'PROCESSING',?,?)
                        """,
                id, user, cart.get(0).shopId(), input.requestId(), address.id(), address.name(), address.phone(),
                address.detail(), input.note(), total, now, now);
        db.update("""
                INSERT INTO order_delivery(order_id,merchandise_cents,packaging_cents,delivery_cents,utensils,slot_ms)
                VALUES(?,?,?,?,?,?)
                """, id, merchandise, fees.packagingFeeCents(), fees.deliveryFeeCents(), input.utensils(),
                input.deliveryAt() == null ? 0 : input.deliveryAt().toEpochMilli());
        for (CartLine line : cart) {
            db.update(
                    "INSERT INTO order_item(order_id,item_id,item_name,price_cents,quantity,flavor) VALUES(?,?,?,?,?,?)",
                    id, line.itemId(), line.name(), line.priceCents(), line.quantity(), line.flavor());
        }
        db.update("DELETE FROM cart_line WHERE user_id=?", user);
        return id;
    }

    void enqueue(String event, String order, String kind, String json) {
        db.update("INSERT INTO order_outbox(event_id,order_id,kind,payload,available_ms) VALUES(?,?,?,?,?)", event,
                order, kind, json, System.currentTimeMillis());
    }

    static String uuid() {
        return UUID.randomUUID().toString().replace("-", "");
    }

    private static Header header(ResultSet r, int i) throws SQLException {
        return new Header(r.getString("id"), r.getLong("user_id"), r.getLong("shop_id"), r.getLong("address_id"),
                r.getString("recipient"), r.getString("phone"), r.getString("delivery_address"), r.getString("note"),
                r.getLong("total_cents"), r.getString("status"), r.getString("reason"), r.getLong("created_ms"),
                r.getLong("updated_ms"), r.getString("payment_method"), r.getLong("reminder_ms"));
    }
}
