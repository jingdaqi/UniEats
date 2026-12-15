package io.unieats.menu;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.util.*;
import java.util.concurrent.*;
import static io.unieats.menu.MenuTypes.*;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:menu-test;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
        "JWT_SECRET=menu-integration-test-key-0000000000", "SERVICE_KEY=menu-integration-service-key-00000000",
        "menu.redis.enabled=${TEST_MENU_REDIS:false}", "spring.data.redis.port=${TEST_MENU_REDIS_PORT:6379}" })
class InventoryTest {
    @Autowired
    CatalogService catalog;
    @Autowired
    CatalogStore store;
    @Autowired
    ReservationService reservations;
    @Autowired
    InitialCatalog initialCatalog;
    @Autowired
    org.springframework.jdbc.core.JdbcTemplate db;

    @Test
    @EnabledIfEnvironmentVariable(named = "TEST_MENU_REDIS", matches = "true")
    void redisCatalogRepairsBrokenSnapshotsAndTracksRevisions(@Autowired MenuRedis cache,
            @Autowired StringRedisTemplate redis) {
        Item dish = dish(3);
        String key = CatalogCacheCodec.key(1, store.revision(1));
        String field = "i:" + dish.id();
        var rows = redis.<String, String>opsForHash();
        Catalog expected = catalog.catalog(1, false);
        assertTrue(expected.items().contains(dish));
        assertEquals(expected, cache.readCatalog(key));
        assertTrue(redis.getExpire(key) > 0 && redis.getExpire(key) <= 300);

        rows.delete(key, field);
        assertNull(cache.readCatalog(key));
        assertEquals(expected, catalog.catalog(1, false));
        assertEquals(expected, cache.readCatalog(key));

        rows.put(key, field, "[invalid");
        assertNull(cache.readCatalog(key));
        assertEquals(expected, catalog.catalog(1, false));
        assertEquals(expected, cache.readCatalog(key));

        rows.put(key, "i:stale", "[]");
        assertEquals(expected, catalog.catalog(1, false));
        assertFalse(rows.hasKey(key, "i:stale"));
        catalog.setSale(1, dish.id(), false);
        String revised = CatalogCacheCodec.key(1, store.revision(1));
        assertNotEquals(key, revised);
        var current = catalog.catalog(1, false);
        assertFalse(current.items().stream().anyMatch(i -> i.id() == dish.id()));
        assertEquals(current, cache.readCatalog(revised));
        assertTrue(catalog.catalog(1, true).items().stream().anyMatch(i -> i.id() == dish.id()));
    }

    Item dish(int stock) {
        return catalog.saveItem(1, null,
                new ItemInput(1L, "DISH", "回归测试饭", null, null, 1200L, stock, true, null, null));
    }

    ReservationInput one(Item item) {
        return new ReservationInput(1, List.of(new Line(item.id(), 1, "")), item.priceCents());
    }

    String order() {
        return UUID.randomUUID().toString();
    }

    @Test
    @org.springframework.transaction.annotation.Transactional
    void initialSeedIsNotReappliedOverExistingBusinessData() {
        db.update("DELETE FROM menu_item WHERE id=6");
        initialCatalog.run(null);
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM menu_item WHERE id=6", Integer.class));
    }

    @Test
    void twelveCustomersCompetingForLastPortion() throws Exception {
        Item last = dish(1);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(12);
        List<Future<Boolean>> results = new ArrayList<>();
        try {
            for (int i = 0; i < 12; i++)
                results.add(pool.submit(() -> {
                    start.await();
                    try {
                        reservations.reserve(order(), one(last));
                        return true;
                    } catch (ResponseStatusException e) {
                        assertEquals(409, e.getStatusCode().value());
                        return false;
                    }
                }));
            start.countDown();
            int successes = 0;
            for (var result : results)
                if (result.get(10, TimeUnit.SECONDS))
                    successes++;
            assertEquals(1, successes);
            assertEquals(0, store.item(last.id()).stock());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void replayAndRepeatedCancellationTouchStockOnlyOnce() {
        Item dish = dish(4);
        String id = order();
        Receipt receipt = reservations.reserve(id, one(dish));
        assertEquals(receipt, reservations.reserve(id, one(dish)));
        assertEquals(3, store.item(dish.id()).stock());
        assertThrows(ResponseStatusException.class,
                () -> reservations.reserve(id, new ReservationInput(1, List.of(new Line(dish.id(), 2, "")), 2400L)));
        reservations.release(id);
        reservations.release(id);
        assertEquals(4, store.item(dish.id()).stock());
        assertThrows(ResponseStatusException.class, () -> reservations.reserve(id, one(dish)));
    }

    @Test
    void cancellationArrivingBeforeReservationWins() {
        Item dish = dish(2);
        String id = order();
        reservations.release(id);
        assertThrows(ResponseStatusException.class, () -> reservations.reserve(id, one(dish)));
        assertEquals(2, store.item(dish.id()).stock());
    }

    @Test
    void comboAndIndividualItemsCompeteForTheSameIngredient() {
        Item child = dish(3);
        Item combo = catalog.saveItem(1, null, new ItemInput(3L, "COMBO", "双份饭", null, null, 2100L, 5, true,
                List.of(), List.of(new Component(child.id(), 2))));
        assertEquals(1, catalog.availableItem(combo.id()).stock());
        String id = order();
        reservations.reserve(id,
                new ReservationInput(1, List.of(new Line(combo.id(), 1, ""), new Line(child.id(), 1, "")), 3300L));
        assertEquals(0, store.item(child.id()).stock());
        assertEquals(4, store.item(combo.id()).stock());
        assertThrows(ResponseStatusException.class, () -> reservations.reserve(order(), one(combo)));
        reservations.release(id);
        assertEquals(3, store.item(child.id()).stock());
        assertEquals(5, store.item(combo.id()).stock());
    }

    @Test
    void failedLineOrChangedPriceRollsBackEntireReservation() {
        Item available = dish(3), soldOut = dish(0);
        assertThrows(ResponseStatusException.class, () -> reservations.reserve(order(), new ReservationInput(1,
                List.of(new Line(available.id(), 2, ""), new Line(soldOut.id(), 1, "")), 3600L)));
        assertThrows(ResponseStatusException.class, () -> reservations.reserve(order(),
                new ReservationInput(1, List.of(new Line(available.id(), 1, "")), 1199L)));
        assertEquals(3, store.item(available.id()).stock());
    }

    @Test
    void offsettingPriceChangesCannotHideAChangedUnitPrice() {
        Item a = dish(1), b = dish(1);
        assertThrows(ResponseStatusException.class, () -> reservations.reserve(order(), new ReservationInput(1,
                List.of(new Line(a.id(), 1, "", 1100L), new Line(b.id(), 1, "", 1300L)), 2400L)));
        assertEquals(1, store.item(a.id()).stock());
        assertEquals(1, store.item(b.id()).stock());
    }

    @Test
    void stoppingAnIngredientStopsItsComboAndPreventsEarlyReactivation() {
        Item child = dish(2);
        Item combo = catalog.saveItem(1, null, new ItemInput(3L, "COMBO", "配套餐", null, null, 1200L, 5, true,
                List.of(), List.of(new Component(child.id(), 1))));
        catalog.setSale(1, child.id(), false);
        assertFalse(store.item(combo.id()).onSale());
        assertThrows(ResponseStatusException.class, () -> catalog.setSale(1, combo.id(), true));
        catalog.deleteItems(1, List.of(child.id(), combo.id()));
        assertThrows(ResponseStatusException.class, () -> store.item(combo.id()));
        assertThrows(ResponseStatusException.class, () -> store.item(child.id()));
    }

    @Test
    void merchantEditsAreScopedAndStudentCatalogSeesCurrentAvailability() {
        Item item = dish(2);
        assertThrows(ResponseStatusException.class, () -> catalog.setSale(2, item.id(), false));
        assertThrows(ResponseStatusException.class, () -> catalog.saveItem(2, null,
                new ItemInput(1L, "DISH", "跨档口", null, null, 100L, 1, true, null, null)));
        assertTrue(catalog.catalog(1, false).items().stream().anyMatch(i -> i.id() == item.id()));
        catalog.setSale(1, item.id(), false);
        assertFalse(catalog.catalog(1, false).items().stream().anyMatch(i -> i.id() == item.id()));
        assertTrue(catalog.catalog(1, true).items().stream().anyMatch(i -> i.id() == item.id()));
        assertThrows(ResponseStatusException.class, () -> reservations.reserve(order(), one(item)));
    }
}
