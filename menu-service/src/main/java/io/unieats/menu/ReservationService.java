package io.unieats.menu;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;

import static io.unieats.menu.MenuErrors.*;
import static io.unieats.menu.MenuTypes.*;

@Service
class ReservationService {
    private final JdbcTemplate db;
    private final TransactionTemplate tx;
    private final MenuJson json;
    private final MenuRedis redis;
    private final CatalogStore store;

    ReservationService(JdbcTemplate db, TransactionTemplate tx, MenuJson json, MenuRedis redis, CatalogStore store) {
        this.db = db;
        this.tx = tx;
        this.json = json;
        this.redis = redis;
        this.store = store;
    }

    Receipt reserve(String orderId, ReservationInput input) {
        validateOrderId(orderId);
        check(input.shopId() > 0 && input.lines() != null && !input.lines().isEmpty() && input.lines().size() <= 100,
                "请选择 1 至 100 个商品条目");
        Set<Long> itemIds = new TreeSet<>();
        List<Line> lines = new ArrayList<>();
        for (Line l : input.lines()) {
            check(l != null && l.itemId() > 0 && l.quantity() > 0 && l.quantity() <= 99, "商品或数量无效");
            String flavor = l.flavor() == null ? "" : l.flavor().strip();
            check(flavor.length() <= 250, "口味选项过长");
            lines.add(new Line(l.itemId(), l.quantity(), flavor, l.expectedUnitPriceCents()));
            itemIds.add(l.itemId());
        }
        lines.sort(
                Comparator.comparingLong(Line::itemId).thenComparing(Line::flavor).thenComparingInt(Line::quantity));
        String digest = hash(json.write(new ReservationInput(input.shopId(), lines, input.expectedTotalCents())));
        return redis.withInventoryLocks(itemIds, () -> tx.execute(status -> {
            Reservation row = lockReservation(orderId);
            if ("RELEASED".equals(row.state()))
                throw conflict("该预留已撤销");
            if ("RESERVED".equals(row.state())) {
                if (!digest.equals(row.digest()))
                    throw conflict("预留编号已用于其他请求");
                return json.read(row.receipt(), Receipt.class);
            }
            long shopId = input.shopId();
            if (!lockShop(shopId))
                throw conflict("档口已打烊");
            List<ReceiptLine> priced = new ArrayList<>();
            Map<Long, Integer> needed = new TreeMap<>();
            Map<Long, Item> loaded = new HashMap<>();
            Set<Long> categories = new HashSet<>();
            store.categories(shopId).stream().filter(Category::enabled).forEach(c -> categories.add(c.id()));
            long total = 0;
            for (Line line : lines) {
                Item item = loaded.computeIfAbsent(line.itemId(), store::item);
                if (item.shopId() != shopId || !item.onSale() || !categories.contains(item.categoryId()))
                    throw conflict("商品已停售或属于其他档口");
                if (line.expectedUnitPriceCents() != null && line.expectedUnitPriceCents() != item.priceCents())
                    throw conflict("商品价格已变更");
                validateFlavor(item.flavors(), line.flavor());
                priced.add(
                        new ReceiptLine(item.id(), item.name(), line.quantity(), item.priceCents(), line.flavor()));
                total += item.priceCents() * line.quantity();
                needed.merge(item.id(), line.quantity(), Integer::sum);
                for (Component part : item.components()) {
                    Item child = loaded.computeIfAbsent(part.itemId(), store::item);
                    if (!child.onSale() || !categories.contains(child.categoryId()))
                        throw conflict("套餐中的菜品已停售");
                    needed.merge(part.itemId(), line.quantity() * part.quantity(), Integer::sum);
                }
            }
            if (input.expectedTotalCents() != null && input.expectedTotalCents() != total)
                throw conflict("商品价格已变更");
            for (var entry : needed.entrySet()) {
                int count = entry.getValue();
                int changed = db.update("""
                        UPDATE menu_item SET stock_qty=stock_qty-?
                        WHERE id=? AND shop_id=? AND on_sale=TRUE AND deleted=FALSE AND stock_qty>=?
                        """, count, entry.getKey(), shopId, count);
                if (changed != 1)
                    throw conflict("库存不足");
                db.update("INSERT INTO menu_movement(reservation_id,item_id,quantity) VALUES(?,?,?)", orderId,
                        entry.getKey(), count);
            }
            Receipt receipt = new Receipt(orderId, shopId, total, priced);
            db.update("""
                    UPDATE menu_reservation SET reservation_state='RESERVED',shop_id=?,request_hash=?,receipt_json=?
                    WHERE reservation_id=?
                    """, shopId, digest, json.write(receipt), orderId);
            store.changed(shopId);
            return receipt;
        }));
    }

    void release(String orderId) {
        validateOrderId(orderId);
        tx.executeWithoutResult(status -> {
            Reservation row = lockReservation(orderId);
            if ("RELEASED".equals(row.state()))
                return;
            if ("RESERVED".equals(row.state())) {
                lockShop(row.shopId());
                List<Component> movement = db.query("""
                        SELECT item_id,quantity FROM menu_movement WHERE reservation_id=? ORDER BY item_id
                        """, (r, n) -> new Component(r.getLong(1), r.getInt(2)), orderId);
                for (Component entry : movement) {
                    db.update("UPDATE menu_item SET stock_qty=stock_qty+? WHERE id=?", entry.quantity(),
                            entry.itemId());
                }
                store.changed(row.shopId());
            }
            // Keep the tombstone even when the cancellation arrives before the first reservation attempt.
            db.update("UPDATE menu_reservation SET reservation_state='RELEASED' WHERE reservation_id=?", orderId);
        });
    }

    private record Reservation(String state, long shopId, String digest, String receipt) {
    }

    private Reservation lockReservation(String id) {
        db.update("""
                INSERT INTO menu_reservation(reservation_id,reservation_state) VALUES(?,'NEW')
                ON DUPLICATE KEY UPDATE reservation_id=menu_reservation.reservation_id
                """, id);
        return db.queryForObject("""
                SELECT reservation_state,shop_id,request_hash,receipt_json FROM menu_reservation
                WHERE reservation_id=? FOR UPDATE
                """, (r, n) -> new Reservation(r.getString(1), r.getLong(2), r.getString(3), r.getString(4)), id);
    }

    private boolean lockShop(long id) {
        return db.query("SELECT shop_open FROM menu_shop WHERE id=? FOR UPDATE", (r, n) -> r.getBoolean(1), id)
                .stream().findFirst().orElseThrow(() -> missing("档口不存在"));
    }

    private void validateOrderId(String id) {
        check(id != null && id.matches("[a-zA-Z0-9_.:-]{1,80}"), "预留编号无效");
    }

    private void validateFlavor(List<Flavor> groups, String value) {
        String[] parts = value.isEmpty() ? new String[0] : value.split(" / ", -1);
        if (parts.length != groups.size())
            throw conflict("请重新选择商品口味");
        for (int i = 0; i < groups.size(); i++) {
            if (!groups.get(i).options().contains(parts[i]))
                throw conflict("商品口味已变更");
        }
    }

    private String hash(String data) {
        try {
            return HexFormat.of()
                    .formatHex(MessageDigest.getInstance("SHA-256").digest(data.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
