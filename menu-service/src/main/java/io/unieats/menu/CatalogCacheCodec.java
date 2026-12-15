package io.unieats.menu;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

import static io.unieats.menu.MenuTypes.*;

/** Redis-only row format. Change the key version when altering any column order. */
final class CatalogCacheCodec {
    private CatalogCacheCodec() {
    }

    static String key(long shopId, long revision) {
        return "unieats:menu:catalog:2:" + shopId + ":" + revision;
    }

    @JsonFormat(shape = JsonFormat.Shape.ARRAY)
    @JsonPropertyOrder({"shop", "categories", "items"})
    private record Header(Shop shop, int categories, int items) {
    }

    @JsonFormat(shape = JsonFormat.Shape.ARRAY)
    @JsonPropertyOrder({"id", "name", "open"})
    private interface ShopRow {}

    @JsonFormat(shape = JsonFormat.Shape.ARRAY)
    @JsonPropertyOrder({"id", "name", "sortOrder", "enabled"})
    private interface CategoryRow {}

    @JsonFormat(shape = JsonFormat.Shape.ARRAY)
    @JsonPropertyOrder({"id", "shopId", "categoryId", "type", "name", "description", "imageUrl",
            "priceCents", "stock", "onSale", "flavors", "components"})
    private interface ItemRow {}

    @JsonFormat(shape = JsonFormat.Shape.ARRAY)
    @JsonPropertyOrder({"name", "options"})
    private interface FlavorRow {}

    @JsonFormat(shape = JsonFormat.Shape.ARRAY)
    @JsonPropertyOrder({"itemId", "quantity"})
    private interface ComponentRow {}

    private static final MenuJson JSON = new MenuJson(JsonMapper.builder()
            .addMixIn(Shop.class, ShopRow.class)
            .addMixIn(Category.class, CategoryRow.class)
            .addMixIn(Item.class, ItemRow.class)
            .addMixIn(Flavor.class, FlavorRow.class)
            .addMixIn(Component.class, ComponentRow.class)
            .enable(DeserializationFeature.FAIL_ON_MISSING_CREATOR_PROPERTIES,
                    DeserializationFeature.FAIL_ON_NULL_CREATOR_PROPERTIES,
                    DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES,
                    DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .build());

    static List<String> encode(Catalog catalog) {
        List<String> fields = new ArrayList<>();
        fields.add("shop");
        fields.add(JSON.write(new Header(catalog.shop(), catalog.categories().size(), catalog.items().size())));
        for (Category category : catalog.categories()) {
            fields.add("c:" + category.id());
            fields.add(JSON.write(category));
        }
        for (Item item : catalog.items()) {
            fields.add("i:" + item.id());
            fields.add(JSON.write(item));
        }
        return fields;
    }

    static Catalog decode(Map<String, String> fields) {
        if (!fields.containsKey("shop"))
            return null;
        Header header = JSON.read(fields.get("shop"), Header.class);
        if (header == null || fields.size() != 1L + header.categories() + header.items())
            return null;
        List<Category> categories = new ArrayList<>();
        List<Item> items = new ArrayList<>();
        for (var entry : fields.entrySet()) {
            String field = entry.getKey();
            if (field.startsWith("c:")) {
                Category category = JSON.read(entry.getValue(), Category.class);
                if (category == null || !field.equals("c:" + category.id()))
                    return null;
                categories.add(category);
            } else if (field.startsWith("i:")) {
                Item item = JSON.read(entry.getValue(), Item.class);
                if (item == null || item.shopId() != header.shop().id() || !field.equals("i:" + item.id()))
                    return null;
                items.add(item);
            }
        }
        if (categories.size() != header.categories() || items.size() != header.items())
            return null;
        categories.sort(Comparator.comparingInt(Category::sortOrder).thenComparingLong(Category::id));
        items.sort(Comparator.comparingLong(Item::id));
        return new Catalog(header.shop(), categories, items);
    }
}
