import java.nio.file.*;
import java.sql.*;
import java.time.*;
import java.util.*;
import org.h2.tools.RunScript;

/** Builds a new, private H2 dataset before the services open their files. */
final class Seed {
    private static final long FIRST_STUDENT = 10001;

    public static void main(String[] args) throws Exception {
        Path dir = Path.of(args[0]).toRealPath();
        try (var files = Files.list(dir)) {
            if (files.findAny().isPresent() || dir.toString().contains(";"))
                throw new IllegalArgumentException("Expected an empty sample database directory");
        }
        try (Connection menu = database(dir, "menu");
             Connection orders = database(dir, "order");
             Connection users = database(dir, "user")) {
            script(menu, "menu-service/src/main/resources/initial-catalog.sql");
            script(menu, "scripts/demo/menu.sql");
            Map<Long, String> names = new HashMap<>();
            Map<Long, Integer> prices = new HashMap<>();
            try (var query = menu.createStatement();
                 var rows = query.executeQuery("SELECT id,item_name,price_cents FROM menu_item WHERE shop_id=1")) {
                while (rows.next()) {
                    names.put(rows.getLong(1), rows.getString(2));
                    prices.put(rows.getLong(1), rows.getInt(3));
                }
            }
            Instant now = Instant.now();
            OrderHistory.seed(orders, names, prices, FIRST_STUDENT,
                    now.atZone(ZoneId.of("Asia/Shanghai")).toLocalDate(), now.toEpochMilli());
            students(users, orders);
            menu.commit();
            orders.commit();
            users.commit();
        }
    }

    private static Connection database(Path dir, String service) throws Exception {
        String url = "jdbc:h2:file:" + dir.resolve(service + "-service") + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE";
        Connection db = DriverManager.getConnection(url, "sa", "");
        db.setAutoCommit(false);
        script(db, service + "-service/src/main/resources/schema.sql");
        return db;
    }

    private static void script(Connection db, String path) throws Exception {
        try (var reader = Files.newBufferedReader(Path.of(path))) {
            RunScript.execute(db, reader);
        }
    }

    private static void students(Connection users, Connection orders) throws SQLException {
        try (var query = orders.createStatement();
             var first = query.executeQuery("SELECT user_id,MIN(created_ms) FROM food_order GROUP BY user_id");
             var account = users.prepareStatement("""
                     INSERT INTO ue_account(id,username,display_name,account_role,enabled,created_at)
                     VALUES(?,?,?,'STUDENT',FALSE,?)
                     """);
             var address = users.prepareStatement("""
                     INSERT INTO ue_address(id,user_id,recipient,phone,detail,latitude,longitude,is_default)
                     VALUES(?,?,?,?,?,31.2305,121.471,TRUE)
                     """)) {
            while (first.next()) {
                long id = first.getLong(1);
                int index = Math.toIntExact(id - FIRST_STUDENT);
                account.setLong(1, id);
                account.setString(2, "sample-" + id);
                account.setString(3, OrderHistory.recipient(index));
                account.setTimestamp(4, new Timestamp(first.getLong(2) - 60_000));
                account.addBatch();
                address.setLong(1, id);
                address.setLong(2, id);
                address.setString(3, OrderHistory.recipient(index));
                address.setString(4, OrderHistory.phone(index));
                address.setString(5, OrderHistory.address(index));
                address.addBatch();
            }
            account.executeBatch();
            address.executeBatch();
        }
    }
}
