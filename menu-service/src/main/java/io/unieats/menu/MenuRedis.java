package io.unieats.menu;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.util.*;
import java.util.function.Supplier;

import static io.unieats.menu.MenuTypes.*;

@Component
class MenuRedis {
    private static final Logger LOG = LoggerFactory.getLogger(MenuRedis.class);
    private static final DefaultRedisScript<Long> UNLOCK = new DefaultRedisScript<>("""
            if redis.call('GET',KEYS[1]) == ARGV[1] then return redis.call('DEL',KEYS[1]) end
            return 0
            """, Long.class);
    private static final DefaultRedisScript<Long> SAVE = new DefaultRedisScript<>("""
            redis.call('DEL',KEYS[1])
            for i=1,#ARGV,2 do redis.call('HSET',KEYS[1],ARGV[i],ARGV[i+1]) end
            return redis.call('EXPIRE',KEYS[1],300)
            """, Long.class);
    private final StringRedisTemplate redis;
    private final boolean enabled;

    MenuRedis(StringRedisTemplate redis, @Value("${menu.redis.enabled:true}") boolean enabled) {
        this.redis = redis;
        this.enabled = enabled;
    }

    Catalog readCatalog(String key) {
        if (!enabled)
            return null;
        try {
            return CatalogCacheCodec.decode(redis.<String, String>opsForHash().entries(key));
        } catch (DataAccessException | IllegalStateException e) {
            LOG.debug("Menu cache miss after read failure", e);
            return null;
        }
    }

    void cache(String key, Catalog catalog) {
        if (!enabled)
            return;
        try {
            redis.execute(SAVE, List.of(key), CatalogCacheCodec.encode(catalog).toArray());
        } catch (DataAccessException | IllegalStateException e) {
            LOG.debug("Menu cache write skipped", e);
        }
    }

    <T> T withInventoryLocks(Collection<Long> itemIds, Supplier<T> transaction) {
        if (!enabled)
            return transaction.get();
        List<String> held = new ArrayList<>();
        String token = UUID.randomUUID().toString();
        long deadline = System.nanoTime() + Duration.ofMillis(1800).toNanos();
        try {
            for (long id : new TreeSet<>(itemIds)) {
                String key = "unieats:menu:stock-lock:" + id;
                while (!Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(key, token, Duration.ofSeconds(15)))) {
                    if (System.nanoTime() >= deadline)
                        throw busy();
                    try {
                        Thread.sleep(25);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        throw busy();
                    }
                }
                held.add(key);
            }
            return transaction.get();
        } catch (org.springframework.data.redis.RedisConnectionFailureException e) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "库存协调服务暂不可用", e);
        } finally {
            Collections.reverse(held);
            for (String key : held) {
                try {
                    redis.execute(UNLOCK, List.of(key), token);
                } catch (DataAccessException e) {
                    LOG.warn("Inventory lease release deferred to expiry for {}", key);
                }
            }
        }
    }

    private ResponseStatusException busy() {
        return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "库存繁忙，请重试");
    }
}
