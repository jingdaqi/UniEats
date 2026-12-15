# Redis memory use for menu catalogs

The [menu service](../src/main/java/io/unieats/menu/MenuRedis.java) stores each stall’s menu in a Redis hash with compact JSON rows. Compared with a separate string containing named JSON for each record, this reduced measured key memory by **52.35% on macOS** and **51.07% on Linux**. The key count fell from 1,320 to 20 (**98.48%**) in both environments.

## Results

Each run used a fresh Redis process. All runs within each environment returned identical totals. The links below contain the measured values and percentage changes.

- [macOS arm64, Redis 8.0.2, libc](redis-8.0.2-macos-arm64.json) — five runs.
- [Linux arm64, Redis 8.12.2, jemalloc 5.3.0](redis-8.12.2-linux-arm64.json) — four runs in Docker.

| Storage layout | Keys | macOS (bytes) | Linux (bytes) |
| --- | ---: | ---: | ---: |
| One string per record, named JSON | 1,320 | 527,888 | 493,031 |
| One hash per stall, named JSON (previous cache) | 20 | 498,096 | 488,046 |
| One string per stall, entire catalog as JSON | 20 | 411,040 | 410,671 |
| One string per record, compact JSON rows | 1,320 | 281,312 | 246,303 |
| **One hash per stall, compact JSON rows (current cache)** | **20** | **251,520** | **241,231** |

Two changes contribute to the result.

- **Grouping records.** With identical named JSON values, hashes saved 5.64% on macOS and 1.01% on Linux over separate strings. With identical compact values, hashes saved 10.59% and 2.06%, respectively.
- **Encoding records.** Within the per-stall hash, compact rows saved 49.50% on macOS and 50.57% on Linux over the previous named JSON values. Removing repeated property names accounts for most of the combined reduction.

## Cache format

Each catalog revision has a separate hash. The `shop` field includes the stall and expected row counts. Category and item fields use `c:<id>` and `i:<id>`. The [cache codec](../src/main/java/io/unieats/menu/CatalogCacheCodec.java) stores typed JSON arrays in a fixed column order, including nested flavours and meal components. HTTP responses and database JSON retain their named properties.

A format version in the key keeps old and new readers separate during a rollout. A Lua script replaces the snapshot and sets a 300-second expiry atomically. An incomplete or unreadable snapshot triggers a database read. Old revisions expire independently, so multiple revisions of a stall can coexist briefly.

## Method

The [Java benchmark](../src/test/java/io/unieats/menu/MenuCacheBenchmark.java) generates 20 stalls, each with one category and 64 dishes. All five layouts use the same 1,280 dishes, equal-length key prefixes and a 300-second expiry. The fixture includes Chinese text, prices, stock levels and flavour options. Each stall contributes 66 records including its shop and category.

The benchmark writes the current format through `MenuRedis.cache`, reads it back through `MenuRedis.readCatalog` and checks every catalog for equality. It reuses the actual hash values for the compact string comparison. Each total sums `MEMORY USAGE key SAMPLES 0` for one complete snapshot per stall.

The results cover the measured menu keys only. They exclude process-wide memory, other application data and overlapping revisions. Redis version, allocator, record sizes and menu contents can change the savings. This experiment measures neither latency nor throughput.

## Reproduction

Run from the repository root with JDK 17, Maven 3.9, Node.js 18 or later and `redis-server` on the path.

```sh
node menu-service/benchmarks/redis-memory.mjs
```

The [launcher](redis-memory.mjs) starts an empty Redis process on an ephemeral loopback port with persistence disabled. The benchmark checks its process ID and database size before writing. The launcher stops the process and removes the temporary directory on exit.

### Docker cross-check

The Linux run used the same Java benchmark against a pinned Redis image. These commands start a disposable container on a loopback port and remove it when the subshell exits.

```sh
(
set -eu
image=redis@sha256:7c001f908c1ff6b7cb87fabf75dce17abea4de0f4a4a1e26d94a43a7c2a4ddb2
cid=$(docker run --rm -d -p 127.0.0.1::6379 "$image" redis-server --save '' --appendonly no)
trap 'docker stop "$cid" >/dev/null' EXIT
for i in 1 2 3 4 5; do
  if [ "$(docker exec "$cid" redis-cli PING 2>/dev/null)" = PONG ]; then break; fi
  sleep 1
done
port=$(docker port "$cid" 6379/tcp | cut -d: -f2)
pid=$(docker exec "$cid" redis-cli --raw INFO server | tr -d '\r' | awk -F: '$1=="process_id" {print $2}')
test -n "$pid"
mvn -q -pl menu-service -am -Dtest=MenuCacheBenchmark -Dsurefire.failIfNoSpecifiedTests=false \
  -Dbenchmark.port="$port" -Dbenchmark.pid="$pid" test
)
```
