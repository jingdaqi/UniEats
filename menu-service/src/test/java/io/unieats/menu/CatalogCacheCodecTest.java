package io.unieats.menu;

import com.fasterxml.jackson.databind.json.JsonMapper;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static io.unieats.menu.MenuTypes.*;
import static org.junit.jupiter.api.Assertions.*;

class CatalogCacheCodecTest {
    private static final Shop SHOP = new Shop(17, "一食堂 · Café ☕", true);
    private static final Category MEALS = new Category(5, "正餐", 10, true);
    private static final Item DISH = new Item(9_007_199_254_740_993L, SHOP.id(), MEALS.id(), "DISH",
            "饭 🍚", "少盐，配 \"时蔬\"\n任选", "/media/rice.png", 1800, 0, true,
            List.of(new Flavor("辣度", List.of("不辣", "微辣"))), List.of());

    private static Map<String, String> fields(Catalog catalog) {
        List<String> encoded = CatalogCacheCodec.encode(catalog);
        Map<String, String> fields = new LinkedHashMap<>();
        for (int i = 0; i < encoded.size(); i += 2)
            assertNull(fields.put(encoded.get(i), encoded.get(i + 1)));
        return fields;
    }

    @Test
    void restoresCatalogOrderAndNestedValuesFromUnorderedRows() {
        Category drinks = new Category(6, "饮品", 10, true);
        Category offers = new Category(9, "套餐", 1, true);
        Item combo = new Item(2, SHOP.id(), offers.id(), "COMBO", "双份饭", "", "", 3200, 0, true,
                List.of(), List.of(new Component(DISH.id(), 2)));
        Catalog unordered = new Catalog(SHOP, List.of(drinks, MEALS, offers), List.of(DISH, combo));
        Catalog expected = new Catalog(SHOP, List.of(offers, MEALS, drinks), List.of(combo, DISH));
        assertEquals(expected, CatalogCacheCodec.decode(fields(unordered)));
    }

    @Test
    void distinguishesEmptyCatalogFromCacheMiss() {
        Catalog empty = new Catalog(new Shop(3, "Closed", false), List.of(), List.of());
        assertEquals(empty, CatalogCacheCodec.decode(fields(empty)));
        assertNull(CatalogCacheCodec.decode(Map.of()));
    }

    @Test
    void rejectsIncompleteRowsAndMismatchedIdentities() {
        var rows = fields(new Catalog(SHOP, List.of(MEALS), List.of(DISH)));
        String item = rows.remove("i:" + DISH.id());
        assertNull(CatalogCacheCodec.decode(rows));
        rows.put("i:42", item);
        assertNull(CatalogCacheCodec.decode(rows));
        rows.remove("i:42");
        rows.put("i:" + DISH.id(), item);
        rows.put("c:99", rows.remove("c:" + MEALS.id()));
        assertNull(CatalogCacheCodec.decode(rows));
        Shop other = new Shop(18, "邻店", true);
        assertNull(CatalogCacheCodec.decode(fields(new Catalog(other, List.of(MEALS), List.of(DISH)))));
    }

    @Test
    void rejectsInvalidJsonInsteadOfReturningAPartialMenu() {
        var rows = fields(new Catalog(SHOP, List.of(MEALS), List.of(DISH)));
        rows.put("i:" + DISH.id(), "[");
        assertThrows(IllegalStateException.class, () -> CatalogCacheCodec.decode(rows));
    }

    @Test
    void compactRowsStayPrivateToTheCache() throws Exception {
        var mapper = JsonMapper.builder().build();
        Catalog catalog = new Catalog(SHOP, List.of(MEALS), List.of(DISH));
        var rows = fields(catalog);
        assertTrue(mapper.readTree(rows.get("i:" + DISH.id())).isArray());
        var payload = mapper.valueToTree(CatalogCacheCodec.decode(rows));
        assertEquals(SHOP.name(), payload.at("/shop/name").textValue());
        assertEquals(DISH.id(), payload.at("/items/0/id").longValue());
        assertEquals("微辣", payload.at("/items/0/flavors/0/options/1").textValue());
    }
}
