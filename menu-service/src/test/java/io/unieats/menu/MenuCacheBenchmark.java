package io.unieats.menu;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;

import java.time.Duration;
import java.util.*;

import static io.unieats.menu.MenuTypes.*;
import static org.junit.jupiter.api.Assertions.*;

/** Run via benchmarks/redis-memory.mjs, which supplies a disposable Redis instance. */
class MenuCacheBenchmark {
    private static final int SHOPS = 20;
    private static final int DISHES = 64;
    private static final MenuJson JSON = new MenuJson(new ObjectMapper());
    private static final DefaultRedisScript<Long> MEMORY = new DefaultRedisScript<>("""
            local total = 0
            for _, key in ipairs(KEYS) do
                local ttl = redis.call('TTL', key)
                if ttl <= 0 or ttl > 300 then return redis.error_reply('Missing key or invalid expiry') end
                total = total + redis.call('MEMORY', 'USAGE', key, 'SAMPLES', 0)
            end
            return total
            """, Long.class);
    private static final DefaultRedisScript<Long> STRINGS = new DefaultRedisScript<>("""
            for i, key in ipairs(KEYS) do redis.call('SET', key, ARGV[i], 'EX', 300) end
            return #KEYS
            """, Long.class);

    @Test
    void compareCatalogLayouts() throws Exception {
        int port = Integer.parseInt(System.getProperty("benchmark.port"));
        var factory = new LettuceConnectionFactory("127.0.0.1", port);
        factory.afterPropertiesSet();
        try (var connection = factory.getConnection()) {
            var info = connection.serverCommands().info("server");
            assertEquals(System.getProperty("benchmark.pid"), info.getProperty("process_id"));
            assertEquals(0L, connection.serverCommands().dbSize());
            var redis = new StringRedisTemplate(factory);
            var cache = new MenuRedis(redis, true);
            long strings = 0, hash = 0, whole = 0, compactStrings = 0, compactHash = 0;
            int records = 0;
            for (int id = 1; id <= SHOPS; id++) {
                Catalog catalog = fixture(id);
                String prefix = "unieats:menu:catalog:" + id + ":1:";
                String key = CatalogCacheCodec.key(id, 1);
                assertEquals(prefix.length() + 1, key.length());
                Map<String, String> original = namedFields(catalog);
                records += original.size();
                strings += measureStrings(redis, prefix + "s", original);
                redis.opsForHash().putAll(prefix + "h", original);
                redis.expire(prefix + "h", Duration.ofSeconds(300));
                hash += redis.execute(MEMORY, List.of(prefix + "h"));
                redis.opsForValue().set(prefix + "j", JSON.write(catalog), Duration.ofSeconds(300));
                whole += redis.execute(MEMORY, List.of(prefix + "j"));

                cache.cache(key, catalog);
                assertEquals(catalog, cache.readCatalog(key));
                var rows = redis.<String, String>opsForHash().entries(key);
                assertEquals(original.keySet(), rows.keySet());
                compactHash += redis.execute(MEMORY, List.of(key));
                compactStrings += measureStrings(redis, prefix + "c", rows);
            }
            assertEquals(2L * records + 3L * SHOPS, connection.serverCommands().dbSize());
            var results = new LinkedHashMap<String, Object>();
            results.put("redis", info.getProperty("redis_version"));
            results.put("allocator", connection.serverCommands().info("memory").getProperty("mem_allocator"));
            results.put("shops", SHOPS);
            results.put("itemsPerShop", DISHES);
            results.put("separateKeys", records);
            results.put("hashKeys", SHOPS);
            results.put("metric", "sum of MEMORY USAGE SAMPLES 0, bytes");
            results.put("separateRecordStrings", strings);
            results.put("catalogHash", hash);
            results.put("wholeCatalogJsonString", whole);
            results.put("compactRecordStrings", compactStrings);
            results.put("compactCatalogHash", compactHash);
            results.put("keyReductionPercent", reduction(records, SHOPS));
            results.put("hashReductionVsSeparateRecordStringsPercent", reduction(strings, hash));
            results.put("compactHashReductionVsSeparateRecordStringsPercent", reduction(strings, compactHash));
            results.put("compactHashReductionVsCatalogHashPercent", reduction(hash, compactHash));
            results.put("compactHashReductionVsCompactStringsPercent", reduction(compactStrings, compactHash));
            System.out.println(new ObjectMapper().writerWithDefaultPrettyPrinter().writeValueAsString(results));
        } finally {
            factory.destroy();
        }
    }

    private static double reduction(long baseline, long actual) {
        return Math.round(10000.0 * (baseline - actual) / baseline) / 100.0;
    }

    private static long measureStrings(StringRedisTemplate redis, String prefix, Map<String, String> fields) {
        var keys = fields.keySet().stream().map(field -> prefix + ":" + field).toList();
        assertEquals((long) keys.size(), redis.execute(STRINGS, keys, fields.values().toArray()));
        return redis.execute(MEMORY, keys);
    }

    private static Map<String, String> namedFields(Catalog catalog) {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("shop", JSON.write(catalog.shop()));
        catalog.categories().forEach(c -> fields.put("c:" + c.id(), JSON.write(c)));
        catalog.items().forEach(i -> fields.put("i:" + i.id(), JSON.write(i)));
        return fields;
    }

    private static Catalog fixture(long shopId) {
        var shop = new Shop(shopId, "校园档口 " + shopId, true);
        var categories = List.of(new Category(1, "校园菜品", 10, true));
        var flavors = List.of(new Flavor("辣度", List.of("不辣", "微辣")));
        List<Item> items = new ArrayList<>();
        for (int i = 0; i < DISHES; i++) {
            items.add(new Item((shopId - 1) * DISHES + i + 1, shopId, 1, "DISH", "时蔬鸡肉饭 " + (i + 1),
                    "当日现制，配两种蔬菜", "", 1600 + i, 50, true, flavors, List.of()));
        }
        return new Catalog(shop, categories, items);
    }
}
