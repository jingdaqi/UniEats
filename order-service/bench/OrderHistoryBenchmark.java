import java.sql.*;
import java.util.*;

/** Isolated, synthetic SQL timing. Temporary table rows disappear when the connection closes. */
public class OrderHistoryBenchmark {
    private static final String BASELINE = """
            SELECT DISTINCT o.* FROM bench_food_order o JOIN bench_order_item i ON i.order_id=o.id
            WHERE o.user_id=? ORDER BY o.created_ms DESC,o.id DESC LIMIT 20 OFFSET ?
            """;
    private static final String OPTIMIZED = """
            SELECT id,user_id,shop_id,status,total_cents,created_ms FROM bench_food_order
            WHERE user_id=? ORDER BY created_ms DESC,id DESC LIMIT 20 OFFSET ?
            """;

    record Query(int user, int offset) {
    }

    record Result(List<Long> visible, long ns) {
    }

    public static void main(String[] args) throws Exception {
        String url = System.getenv().getOrDefault("BENCH_JDBC_URL", "jdbc:h2:mem:historybench;MODE=MySQL");
        String user = System.getenv().getOrDefault("BENCH_DB_USER", "sa");
        String password = System.getenv().getOrDefault("BENCH_DB_PASSWORD", "");
        try (Connection db = DriverManager.getConnection(url, user, password)) {
            String id = db.getMetaData().getDatabaseProductName() + " "
                    + db.getMetaData().getDatabaseProductVersion();
            System.out.println("Engine: " + id);
            int rows = 40_000, users = 300, samples = 60;
            create(db, rows, users);
            List<Query> workload = new ArrayList<>();
            Random random = new Random(20261214);
            for (int i = 0; i < samples; i++)
                workload.add(new Query(1 + random.nextInt(users), 20 * random.nextInt(4)));
            for (int i = 0; i < 10; i++)
                run(db, BASELINE, workload.get(i));
            List<Result> baseline = new ArrayList<>();
            for (Query q : workload)
                baseline.add(run(db, BASELINE, q));
            try (Statement s = db.createStatement()) {
                s.execute("CREATE INDEX bench_ix_history ON bench_food_order(user_id,created_ms,id)");
            }
            for (int i = 0; i < 10; i++)
                run(db, OPTIMIZED, workload.get(i));
            List<Result> optimized = new ArrayList<>();
            for (int i = 0; i < samples; i++) {
                Result result = run(db, OPTIMIZED, workload.get(i));
                if (!baseline.get(i).visible.equals(result.visible))
                    throw new IllegalStateException("mismatched page " + i);
                optimized.add(result);
            }
            System.out.printf(Locale.ROOT,
                    "Rows: %,d orders + %,d lines. %,d users. %d warm trials per query. All page signatures equal.%n",
                    rows, 2 * rows, users, samples);
            double before = print("Baseline", baseline), after = print("Optimized", optimized);
            System.out.printf(Locale.ROOT, "Mean reduction: %.2f%%%n", 100 * (before - after) / before);
        }
    }

    private static double print(String name, List<Result> results) {
        double[] ms = results.stream().mapToDouble(r -> r.ns / 1e6).sorted().toArray();
        double mean = Arrays.stream(ms).average().orElseThrow();
        System.out.printf(Locale.ROOT, "%s    mean %.3f ms    median %.3f ms    p95 %.3f ms%n", name, mean,
                (ms[ms.length / 2 - 1] + ms[ms.length / 2]) / 2, ms[(int) Math.ceil(ms.length * .95) - 1]);
        return mean;
    }

    private static Result run(Connection db, String sql, Query query) throws SQLException {
        List<Long> visible = new ArrayList<>();
        long start = System.nanoTime();
        try (PreparedStatement p = db.prepareStatement(sql)) {
            p.setInt(1, query.user);
            p.setInt(2, query.offset);
            try (ResultSet r = p.executeQuery()) {
                while (r.next()) {
                    visible.add(r.getLong("id"));
                    visible.add(r.getLong("user_id"));
                    visible.add(r.getLong("shop_id"));
                    visible.add(r.getLong("total_cents"));
                    visible.add(r.getLong("created_ms"));
                    visible.add((long) r.getString("status").hashCode());
                }
            }
        }
        return new Result(visible, System.nanoTime() - start);
    }

    private static void create(Connection db, int rows, int users) throws SQLException {
        try (Statement s = db.createStatement()) {
            s.execute(
                    """
                            CREATE TEMPORARY TABLE bench_food_order(id BIGINT PRIMARY KEY,user_id BIGINT NOT NULL,
                              shop_id BIGINT NOT NULL,status VARCHAR(20) NOT NULL,total_cents BIGINT NOT NULL,created_ms BIGINT NOT NULL,
                              address_detail VARCHAR(256) NOT NULL,note VARCHAR(128) NOT NULL)
                            """);
            s.execute(
                    "CREATE TEMPORARY TABLE bench_order_item(order_id BIGINT NOT NULL,item_id INT NOT NULL,PRIMARY KEY(order_id,item_id))");
        }
        db.setAutoCommit(false);
        try (PreparedStatement p = db.prepareStatement("INSERT INTO bench_food_order VALUES(?,?,?,?,?,?,?,?)");
                PreparedStatement l = db.prepareStatement("INSERT INTO bench_order_item VALUES(?,?)")) {
            for (int i = 1; i <= rows; i++) {
                p.setLong(1, i);
                p.setInt(2, 1 + i % users);
                p.setInt(3, 1 + i % 5);
                p.setString(4, i % 8 == 0 ? "CANCELLED" : "COMPLETED");
                p.setInt(5, 1200 + (i % 50) * 20);
                p.setLong(6, 1700000000000L + i * 1000L);
                p.setString(7, "Campus dormitory " + (1 + i % 20) + " Room " + (100 + i % 300));
                p.setString(8, i % 3 == 0 ? "Extra chopsticks" : "");
                p.addBatch();
                for (int j = 1; j <= 2; j++) {
                    l.setInt(1, i);
                    l.setInt(2, j);
                    l.addBatch();
                }
                if (i % 500 == 0) {
                    p.executeBatch();
                    l.executeBatch();
                }
            }
            p.executeBatch();
            l.executeBatch();
        }
        db.commit();
        db.setAutoCommit(true);
    }
}
