package io.unieats.menu;

import io.unieats.common.Actor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import static io.unieats.menu.MenuErrors.*;
import static io.unieats.menu.MenuTypes.*;

@RestController
class MenuController {
    private final CatalogService catalog;
    private final CatalogStore store;
    private final ReservationService inventory;

    MenuController(CatalogService catalog, CatalogStore store, ReservationService inventory) {
        this.catalog = catalog;
        this.store = store;
        this.inventory = inventory;
    }

    private long shopId() {
        return Actor.require("MERCHANT").shopId();
    }

    @GetMapping("/api/menu/shops")
    List<Shop> shops() {
        return store.shops();
    }

    @GetMapping("/api/menu/shops/{id}/catalog")
    Catalog browse(@PathVariable long id) {
        return catalog.catalog(id, false);
    }

    @GetMapping("/api/menu/manage/catalog")
    Catalog manage() {
        return catalog.catalog(shopId(), true);
    }

    record OpenUpdate(Boolean open) {
    }

    @PatchMapping("/api/menu/manage/shop")
    Shop setShop(@RequestBody OpenUpdate update) {
        check(update.open() != null, "缺少营业状态");
        return catalog.setOpen(shopId(), update.open());
    }

    @PostMapping("/api/menu/manage/categories")
    @ResponseStatus(HttpStatus.CREATED)
    Category createCategory(@RequestBody CategoryInput data) {
        return catalog.saveCategory(shopId(), null, data);
    }

    @PutMapping("/api/menu/manage/categories/{id}")
    Category editCategory(@PathVariable long id, @RequestBody CategoryInput data) {
        return catalog.saveCategory(shopId(), id, data);
    }

    @DeleteMapping("/api/menu/manage/categories/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void removeCategory(@PathVariable long id) {
        catalog.deleteCategory(shopId(), id);
    }

    @PostMapping("/api/menu/manage/items")
    @ResponseStatus(HttpStatus.CREATED)
    Item createItem(@RequestBody ItemInput data) {
        return catalog.saveItem(shopId(), null, data);
    }

    @PutMapping("/api/menu/manage/items/{id}")
    Item editItem(@PathVariable long id, @RequestBody ItemInput data) {
        return catalog.saveItem(shopId(), id, data);
    }

    record SaleUpdate(Boolean onSale) {
    }

    @PatchMapping("/api/menu/manage/items/{id}/availability")
    Item setSale(@PathVariable long id, @RequestBody SaleUpdate update) {
        check(update.onSale() != null, "缺少起售状态");
        return catalog.setSale(shopId(), id, update.onSale());
    }

    record StockUpdate(Integer delta) {
    }

    @PatchMapping("/api/menu/manage/items/{id}/stock")
    Item moveStock(@PathVariable long id, @RequestBody StockUpdate update) {
        check(update.delta() != null, "缺少调整数量");
        return catalog.moveStock(shopId(), id, update.delta());
    }

    @DeleteMapping("/api/menu/manage/items/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void removeItem(@PathVariable long id) {
        catalog.deleteItem(shopId(), id);
    }

    @DeleteMapping("/api/menu/manage/items")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void removeItems(@RequestParam List<Long> ids) {
        catalog.deleteItems(shopId(), ids);
    }

    @GetMapping("/internal/menu/items/{id}")
    Item item(@PathVariable long id) {
        return catalog.availableItem(id);
    }

    @PostMapping("/internal/menu/reservations/{orderId}")
    Receipt reserve(@PathVariable String orderId, @RequestBody ReservationInput input) {
        return inventory.reserve(orderId, input);
    }

    @PostMapping("/internal/menu/reservations/{orderId}/release")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void release(@PathVariable String orderId) {
        inventory.release(orderId);
    }
}
