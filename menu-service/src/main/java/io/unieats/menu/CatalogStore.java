package io.unieats.menu;

import com.fasterxml.jackson.core.type.TypeReference;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

import java.sql.Statement;
import java.util.*;
import static io.unieats.menu.MenuTypes.*;
import static io.unieats.menu.MenuErrors.*;

@Repository
class CatalogStore {
    private static final String ITEM_COLUMNS = """
            SELECT id,shop_id,category_id,item_kind,item_name,description,image_url,price_cents,
                   stock_qty,on_sale,flavors_json FROM menu_item
            """;
    private static final TypeReference<List<Flavor>> FLAVORS = new TypeReference<>() {
    };
    private static final RowMapper<Shop> SHOP = (r, n) -> new Shop(r.getLong("id"), r.getString("shop_name"),
            r.getBoolean("shop_open"));
    private final JdbcTemplate db;
    private final RowMapper<Item> itemMapper;

    CatalogStore(JdbcTemplate db, MenuJson json) {
        this.db = db;
        itemMapper = (r, n) -> new Item(r.getLong("id"), r.getLong("shop_id"), r.getLong("category_id"),
                r.getString("item_kind"), r.getString("item_name"), r.getString("description"),
                r.getString("image_url"), r.getLong("price_cents"), r.getInt("stock_qty"), r.getBoolean("on_sale"),
                json.read(r.getString("flavors_json"), FLAVORS), List.of());
    }

    List<Shop> shops() {
        return db.query("SELECT id,shop_name,shop_open FROM menu_shop ORDER BY id", SHOP);
    }

    Shop shop(long id) {
        return db.query("SELECT id,shop_name,shop_open FROM menu_shop WHERE id=?", SHOP, id).stream().findFirst()
                .orElseThrow(() -> missing("档口不存在"));
    }

    long revision(long shopId) {
        return db.query("SELECT catalog_version FROM menu_shop WHERE id=?", (r, n) -> r.getLong(1), shopId).stream()
                .findFirst().orElseThrow(() -> missing("档口不存在"));
    }

    void changed(long shopId) {
        db.update("UPDATE menu_shop SET catalog_version=catalog_version+1 WHERE id=?", shopId);
    }

    List<Category> categories(long shopId) {
        return db.query("""
                SELECT id,category_name,sort_order,enabled FROM menu_category
                WHERE shop_id=? AND deleted=FALSE ORDER BY sort_order,id
                """, (r, n) -> new Category(r.getLong(1), r.getString(2), r.getInt(3), r.getBoolean(4)), shopId);
    }

    List<Item> items(long shopId) {
        List<Item> items = db.query(ITEM_COLUMNS + " WHERE shop_id=? AND deleted=FALSE ORDER BY id", itemMapper,
                shopId);
        Map<Long, List<Component>> parts = new HashMap<>();
        db.query("""
                SELECT c.combo_id,c.item_id,c.quantity FROM menu_component c
                JOIN menu_item i ON i.id=c.combo_id WHERE i.shop_id=? AND i.deleted=FALSE
                ORDER BY c.combo_id,c.item_id
                """, r -> {
            parts.computeIfAbsent(r.getLong(1), ignored -> new ArrayList<>())
                    .add(new Component(r.getLong(2), r.getInt(3)));
        }, shopId);
        return items.stream().map(i -> i.withComponents(parts.getOrDefault(i.id(), List.of()))).toList();
    }

    Item item(long id) {
        Item item = db.query(ITEM_COLUMNS + " WHERE id=? AND deleted=FALSE", itemMapper, id).stream().findFirst()
                .orElseThrow(() -> missing("商品不存在"));
        if (!"COMBO".equals(item.type()))
            return item;
        return item.withComponents(db.query("""
                SELECT item_id,quantity FROM menu_component WHERE combo_id=? ORDER BY item_id
                """, (r, n) -> new Component(r.getLong(1), r.getInt(2)), id));
    }

    long insert(String sql, Object... values) {
        GeneratedKeyHolder keys = new GeneratedKeyHolder();
        db.update(c -> {
            var ps = c.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS);
            for (int i = 0; i < values.length; i++)
                ps.setObject(i + 1, values[i]);
            return ps;
        }, keys);
        return Objects.requireNonNull(keys.getKey()).longValue();
    }
}
