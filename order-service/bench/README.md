# Order history query benchmark

[OrderHistoryBenchmark.java](OrderHistoryBenchmark.java) compares two ways to fetch a customer's order history. Both queries sort by creation time and order ID, newest first.

- The baseline joins order headers to line items and selects `DISTINCT o.*` to remove duplicate headers.
- The second query reads six columns directly from the order table after adding an index on `(user_id, created_ms, id)`.

## Results

| Database and connection | Baseline mean | Indexed mean | Baseline p95 | Indexed p95 | Mean reduction |
| --- | ---: | ---: | ---: | ---: | ---: |
| MySQL 5.7.44 over loopback | 7.571 ms | 0.476 ms | 8.012 ms | 0.848 ms | 93.72% |
| H2 2.3.232 in the same JVM | 1.332 ms | 0.212 ms | 1.931 ms | 0.255 ms | 84.05% |

The benchmark calculates reductions before rounding the displayed times. The comparison combines three changes, so it cannot isolate the effect of the index alone.

## Workload

The fixture contains 40,000 orders for 300 customers and exactly two line items per order. A fixed seed (`20261214`) selects customers and pages from the first four pages of 20 orders each. Each query runs 10 warm-ups followed by the same 60 measured requests. The program compares page signatures built from the order ID, customer ID, stall ID, total, creation time and status hash.

Timing covers JDBC statement preparation, execution and result retrieval on one connection with a warm cache. The test excludes concurrent traffic, deep pagination, cold starts and HTTP serialization.

## Reproduction

Both commands run from the repository root with JDK 17 or later. Each run creates temporary tables that disappear when the connection closes.

### H2

The default configuration uses an in-memory database in MySQL compatibility mode. The example assumes the H2 driver is in the default Maven cache and the `BENCH_*` environment variables are unset.

```sh
H2_JAR="$HOME/.m2/repository/com/h2database/h2/2.3.232/h2-2.3.232.jar"
java -cp "$H2_JAR" order-service/bench/OrderHistoryBenchmark.java
```

### MySQL

The example uses a dedicated `unieats_bench` database and an account with permission to create temporary tables. Set `MYSQL_JAR` to the path of the MySQL Connector/J JAR and export the account password as `BENCH_DB_PASSWORD` before running the benchmark.

```sh
export BENCH_JDBC_URL='jdbc:mysql://127.0.0.1:3306/unieats_bench?rewriteBatchedStatements=true'
export BENCH_DB_USER='unieats_bench'
java -cp "$MYSQL_JAR" order-service/bench/OrderHistoryBenchmark.java
```
