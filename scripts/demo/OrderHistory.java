import java.nio.charset.StandardCharsets;
import java.sql.*;
import java.time.*;
import java.util.*;

final class OrderHistory {
    private static final ZoneId CAMPUS = ZoneId.of("Asia/Shanghai");
    private static final List<String> SPICE = List.of("不辣", "微辣", "中辣");
    private static final List<String> ACTIVE = List.of("DELIVERING", "DELIVERING", "ACCEPTED", "ACCEPTED",
            "PAID", "PAID", "PAID");

    static String recipient(int index) {
        return "Student " + (index + 1);
    }

    static String phone(int index) {
        return "0000" + (1000000 + index);
    }

    static String address(int index) {
        return "Hall " + (1 + index / 100) + ", Room " + (101 + index % 100);
    }

    // Each pair specifies a menu item ID and the number of portions sold.
    private static List<Long> portions(int... pairs) {
        List<Long> items = new ArrayList<>();
        for (int i = 0; i < pairs.length; i += 2)
            items.addAll(Collections.nCopies(pairs[i + 1], (long) pairs[i]));
        return items;
    }

    static void seed(Connection orders, Map<Long, String> names, Map<Long, Integer> prices,
            long firstStudentId, LocalDate today, long nowMillis) throws SQLException {
        Random random = new Random(7129);
        List<Long> meals = portions(1, 26, 2, 20, 4, 16, 7, 13, 8, 10, 9, 9, 10, 7, 16, 6, 18, 5, 17, 4);
        List<Long> sides = portions(3, 14, 11, 8, 12, 4, 13, 4, 14, 2, 15, 2);
        sides.addAll(Collections.nCopies(meals.size() - sides.size(), 0L));
        Collections.shuffle(meals, random);
        Collections.shuffle(sides, random);

        try (PreparedStatement header = orders.prepareStatement("""
                INSERT INTO food_order (id, user_id, shop_id, request_id, address_id, recipient, phone,
                    delivery_address, note, total_cents, status, reason, created_ms, updated_ms,
                    payment_method, payment_reference, refund_status)
                VALUES (?, ?, 1, ?, ?, ?, ?, ?, '', ?, ?, ?, ?, ?, 'DEMO', ?, ?)
                """);
             PreparedStatement line = orders.prepareStatement("""
                INSERT INTO order_item (order_id, item_id, item_name, price_cents, quantity, flavor)
                VALUES (?, ?, ?, ?, 1, ?)
                """);
             PreparedStatement delivery = orders.prepareStatement("""
                INSERT INTO order_delivery (order_id, merchandise_cents, packaging_cents, delivery_cents, utensils, slot_ms)
                VALUES (?, ?, 0, 0, 1, 0)
                """)) {
            List<Integer> returning = new ArrayList<>();
            for (int ago = 29; ago >= 0; ago--) {
                LocalDate date = today.minusDays(ago);
                boolean weekend = date.getDayOfWeek().getValue() >= 6;
                int count = ago == 0 ? 128 : (weekend ? 91 : 119) - ago + random.nextInt(29);
                int newcomers = switch (ago) {
                    case 29 -> count;
                    case 0 -> 32;
                    default -> Math.max(count - returning.size(), (568 - returning.size()) / ago);
                };
                Collections.shuffle(returning, random);
                List<Integer> customers = new ArrayList<>(returning.subList(0, count - newcomers));
                for (int n = 0; n < newcomers; n++) {
                    customers.add(returning.size());
                    returning.add(returning.size());
                }
                Collections.shuffle(customers, random);
                int sold = 0;
                long midnight = date.atStartOfDay(CAMPUS).toInstant().toEpochMilli();
                long end = Math.min(nowMillis, midnight + Duration.ofHours(21).toMillis());
                for (int i = 0; i < count; i++) {
                    int active = ago == 0 ? i - (count - ACTIVE.size()) : -1;
                    boolean cancelled = active < 0 && (ago == 0 ? i % 24 == 12 : random.nextInt(20) == 0);
                    String status = active >= 0 ? ACTIVE.get(active) : cancelled ? "CANCELLED" : "COMPLETED";
                    // Today's completed orders use each sampled basket once. Earlier days use replacement.
                    int basket = ago == 0 && !cancelled && active < 0 ? sold++ : random.nextInt(meals.size());
                    int student = customers.get(i);
                    String id = UUID.nameUUIDFromBytes((date + ":" + i).getBytes(StandardCharsets.UTF_8))
                            .toString().replace("-", "");
                    int cents = 0;
                    for (long item : new long[]{meals.get(basket), sides.get(basket)}) {
                        if (item == 0)
                            continue;
                        int price = prices.get(item);
                        cents += price;
                        String flavor = item == 2 ? SPICE.get(random.nextInt(SPICE.size())) : "";
                        batch(line, id, item, names.get(item), price, flavor);
                    }
                    long created;
                    if (active >= 0) {
                        created = Math.max(midnight, nowMillis - (ACTIVE.size() - active) * 90_000L);
                    } else {
                        int minute = (random.nextBoolean() ? 10 : 16) * 60 + random.nextInt(210);
                        created = midnight + (end - midnight) * minute / (21 * 60);
                    }
                    long elapsed = active >= 0 ? 45_000L : (15 + random.nextInt(25)) * 60_000L;
                    long updated = Math.min(nowMillis, created + elapsed);
                    long userId = firstStudentId + student;
                    batch(header, id, userId, id, userId, recipient(student), phone(student), address(student),
                            cents, status, cancelled ? "顾客取消" : "", created, updated, "demo-" + id,
                            cancelled ? "SUCCEEDED" : "NONE");
                    batch(delivery, id, cents);
                }
                header.executeBatch();
                line.executeBatch();
                delivery.executeBatch();
            }
        }
    }

    private static void batch(PreparedStatement statement, Object... values) throws SQLException {
        for (int i = 0; i < values.length; i++)
            statement.setObject(i + 1, values[i]);
        statement.addBatch();
    }
}
