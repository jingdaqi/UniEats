package io.unieats.menu;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;
import static io.unieats.menu.MenuErrors.*;
import static io.unieats.menu.MenuTypes.*;

@Service
class CatalogService {
    private final JdbcTemplate db;
    private final CatalogStore store;
    private final MenuRedis redis;
    private final MenuJson json;

    CatalogService(JdbcTemplate db, CatalogStore store, MenuRedis redis, MenuJson json) {
        this.db = db;
        this.store = store;
        this.redis = redis;
        this.json = json;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Catalog catalog(long shopId, boolean merchant) {
        String key = CatalogCacheCodec.key(shopId, store.revision(shopId));
        if (!merchant) {
            Catalog cached = redis.readCatalog(key);
            if (cached != null && cached.shop().id() == shopId)
                return cached;
        }
        Shop shop = store.shop(shopId);
        List<Category> categories = store.categories(shopId);
        List<Item> items = store.items(shopId);
        if (merchant)
            return new Catalog(shop, categories, items);

        List<Category> visible = categories.stream().filter(Category::enabled).toList();
        Set<Long> categoryIds = visible.stream().map(Category::id).collect(Collectors.toSet());
        Map<Long, Item> active = items.stream().filter(i -> i.onSale() && categoryIds.contains(i.categoryId()))
                .collect(Collectors.toMap(Item::id, Function.identity()));
        List<Item> listed = new ArrayList<>();
        for (Item i : items) {
            if (!active.containsKey(i.id()))
                continue;
            int available = i.stock();
            boolean eligible = true;
            for (Component part : i.components()) {
                Item ingredient = active.get(part.itemId());
                if (ingredient == null) {
                    eligible = false;
                    break;
                }
                available = Math.min(available, ingredient.stock() / part.quantity());
            }
            if (eligible)
                listed.add(i.withStock(available));
        }
        Catalog result = new Catalog(shop, visible, listed);
        redis.cache(key, result);
        return result;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Item availableItem(long itemId) {
        Item item = store.item(itemId);
        Catalog latest = catalog(item.shopId(), false);
        if (!latest.shop().open())
            throw conflict("档口已打烊");
        return latest.items().stream().filter(i -> i.id() == itemId).findFirst().orElseThrow(() -> conflict("商品已停售"));
    }

    @Transactional
    public Shop setOpen(long shopId, boolean open) {
        db.update("UPDATE menu_shop SET shop_open=?,catalog_version=catalog_version+1 WHERE id=?", open, shopId);
        return store.shop(shopId);
    }

    private void lockShop(long shopId) {
        // Serialize catalog edits to protect category/ingredient relationships across concurrent merchants.
        var rows = db.query("SELECT id FROM menu_shop WHERE id=? FOR UPDATE", (r, n) -> r.getLong(1), shopId);
        if (rows.isEmpty())
            throw missing("档口不存在");
    }

    private void categoryExists(long shopId, long id) {
        if (db.queryForObject("SELECT COUNT(*) FROM menu_category WHERE id=? AND shop_id=? AND deleted=FALSE",
                Integer.class, id, shopId) == 0)
            throw missing("分类不存在");
    }

    private Item ownedItem(long shopId, long id) {
        Item row = store.item(id);
        if (row.shopId() != shopId)
            throw missing("商品不存在");
        return row;
    }

    @Transactional
    public Category saveCategory(long shopId, Long id, CategoryInput data) {
        lockShop(shopId);
        String name = required(data.name(), 80);
        int sort = data.sortOrder() == null ? 0 : data.sortOrder();
        boolean enabled = !Boolean.FALSE.equals(data.enabled());
        if (id == null) {
            id = store.insert("INSERT INTO menu_category(shop_id,category_name,sort_order,enabled) VALUES(?,?,?,?)",
                    shopId, name, sort, enabled);
        } else {
            categoryExists(shopId, id);
            db.update("UPDATE menu_category SET category_name=?,sort_order=?,enabled=? WHERE id=?", name, sort,
                    enabled, id);
        }
        store.changed(shopId);
        return new Category(id, name, sort, enabled);
    }

    @Transactional
    public void deleteCategory(long shopId, long id) {
        lockShop(shopId);
        categoryExists(shopId, id);
        if (db.queryForObject("SELECT COUNT(*) FROM menu_item WHERE category_id=? AND deleted=FALSE", Integer.class,
                id) > 0)
            throw conflict("请先移走分类内的商品");
        db.update("UPDATE menu_category SET deleted=TRUE WHERE id=?", id);
        store.changed(shopId);
    }

    @Transactional
    public Item saveItem(long shopId, Long id, ItemInput data) {
        lockShop(shopId);
        check(data.categoryId() != null, "缺少商品分类");
        categoryExists(shopId, data.categoryId());
        String type = required(data.type(), 8);
        check("DISH".equals(type) || "COMBO".equals(type), "商品类型无效");
        String name = required(data.name(), 100);
        String description = bounded(data.description(), 400);
        String image = bounded(data.imageUrl(), 1000);
        check(image.isEmpty() || image.startsWith("https://") || (image.startsWith("/") && !image.startsWith("//")),
                "图片地址应为 HTTPS 链接或站内路径");
        check(data.priceCents() != null && data.priceCents() >= 0 && data.priceCents() <= 10000000, "价格无效");
        int stock = data.stock() == null ? 0 : data.stock();
        check(stock >= 0 && stock <= 1000000, "库存无效");
        boolean onSale = !Boolean.FALSE.equals(data.onSale());
        List<Flavor> flavors = normalizeFlavors(data.flavors());
        List<Component> parts = data.components() == null ? List.of() : data.components();
        check(parts.size() <= 40, "套餐最多包含 40 种菜品");
        check("COMBO".equals(type) == !parts.isEmpty(), "仅套餐可配置组成菜品，且至少选一道菜品");
        Set<Long> seen = new HashSet<>();
        for (Component p : parts) {
            check(p != null && p.quantity() > 0 && p.quantity() <= 100 && seen.add(p.itemId()), "套餐组成无效");
            Item ingredient = ownedItem(shopId, p.itemId());
            check("DISH".equals(ingredient.type()), "套餐只能包含本档口菜品");
            if (onSale && !ingredient.onSale())
                throw conflict("请先起售套餐中的全部菜品");
        }
        if (id == null) {
            id = store.insert("""
                    INSERT INTO menu_item(shop_id,category_id,item_kind,item_name,description,image_url,price_cents,
                    stock_qty,on_sale,flavors_json) VALUES(?,?,?,?,?,?,?,?,?,?)
                    """, shopId, data.categoryId(), type, name, description, image, data.priceCents(), stock, onSale,
                    json.write(flavors));
        } else {
            Item original = ownedItem(shopId, id);
            check(original.type().equals(type), "不能修改商品类型");
            db.update("""
                    UPDATE menu_item SET category_id=?,item_name=?,description=?,image_url=?,price_cents=?,
                    on_sale=?,flavors_json=? WHERE id=?
                    """, data.categoryId(), name, description, image, data.priceCents(), onSale, json.write(flavors),
                    id);
            db.update("DELETE FROM menu_component WHERE combo_id=?", id);
        }
        if (!onSale && "DISH".equals(type))
            stopDependentCombos(id);
        for (Component part : parts) {
            db.update("INSERT INTO menu_component(combo_id,item_id,quantity) VALUES(?,?,?)", id, part.itemId(),
                    part.quantity());
        }
        store.changed(shopId);
        return store.item(id);
    }

    @Transactional
    public Item setSale(long shopId, long id, boolean sale) {
        lockShop(shopId);
        Item item = ownedItem(shopId, id);
        if (sale && "COMBO".equals(item.type())) {
            for (Component part : item.components()) {
                if (!store.item(part.itemId()).onSale())
                    throw conflict("请先起售套餐中的全部菜品");
            }
        }
        db.update("UPDATE menu_item SET on_sale=? WHERE id=?", sale, id);
        if (!sale && "DISH".equals(item.type()))
            stopDependentCombos(id);
        store.changed(shopId);
        return store.item(id);
    }

    private void stopDependentCombos(long dishId) {
        db.update("""
                UPDATE menu_item SET on_sale=FALSE
                WHERE id IN (SELECT combo_id FROM menu_component WHERE item_id=?)
                """, dishId);
    }

    @Transactional
    public Item moveStock(long shopId, long id, int delta) {
        lockShop(shopId);
        ownedItem(shopId, id);
        check(delta != 0 && Math.abs((long) delta) <= 1000000, "调整数量无效");
        int updated = db.update(
                "UPDATE menu_item SET stock_qty=stock_qty+? WHERE id=? AND stock_qty+? BETWEEN 0 AND 100000000",
                delta, id, delta);
        if (updated != 1)
            throw conflict("调整后库存越界");
        store.changed(shopId);
        return store.item(id);
    }

    @Transactional
    public void deleteItem(long shopId, long id) {
        lockShop(shopId);
        Item item = ownedItem(shopId, id);
        if (item.onSale())
            throw conflict("请先停售该商品");
        if (db.queryForObject("""
                SELECT COUNT(*) FROM menu_component c JOIN menu_item i ON i.id=c.combo_id
                WHERE c.item_id=? AND i.deleted=FALSE
                """, Integer.class, id) > 0)
            throw conflict("请先从套餐中移除该菜品");
        db.update("UPDATE menu_item SET deleted=TRUE,on_sale=FALSE WHERE id=?", id);
        store.changed(shopId);
    }

    @Transactional
    public void deleteItems(long shopId, List<Long> ids) {
        check(ids != null && !ids.isEmpty() && ids.size() <= 100, "请选择 1 至 100 个商品");
        lockShop(shopId);
        List<Item> toDelete = ids.stream().distinct().map(id -> ownedItem(shopId, id))
                .sorted(Comparator.comparing(Item::type)).toList(); // COMBO before DISH
        for (Item item : toDelete)
            deleteItem(shopId, item.id());
    }

    private List<Flavor> normalizeFlavors(List<Flavor> flavors) {
        if (flavors == null)
            return List.of();
        check(flavors.size() <= 6, "最多允许 6 组口味");
        Set<String> names = new HashSet<>();
        List<Flavor> result = new ArrayList<>();
        for (Flavor group : flavors) {
            check(group != null && group.options() != null && !group.options().isEmpty()
                    && group.options().size() <= 16, "口味选项数量无效");
            String name = required(group.name(), 32);
            check(names.add(name), "口味组重名");
            Set<String> options = new LinkedHashSet<>();
            for (String raw : group.options()) {
                String option = required(raw, 32);
                check(!option.contains(" / ") && options.add(option), "口味选项无效");
            }
            result.add(new Flavor(name, List.copyOf(options)));
        }
        return result;
    }

    static String required(String value, int max) {
        check(value != null && !value.isBlank() && value.strip().length() <= max, "必填字段为空或过长");
        return value.strip();
    }

    private static String bounded(String value, int max) {
        if (value == null)
            return "";
        check(value.length() <= max, "字段过长");
        return value.strip();
    }
}
