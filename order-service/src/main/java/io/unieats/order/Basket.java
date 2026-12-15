package io.unieats.order;

import feign.FeignException;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import static io.unieats.order.Contracts.*;
import static io.unieats.order.OrderErrors.*;

@Service
class Basket {
    final OrdersDb store;
    final MenuClient menu;
    final TransactionTemplate tx;

    Basket(OrdersDb store, MenuClient menu, TransactionTemplate tx) {
        this.store = store;
        this.menu = menu;
        this.tx = tx;
    }

    List<CartLine> set(long user, CartInput input) {
        String flavor = input.flavor() == null ? "" : input.flavor().strip();
        if (input.itemId() < 1 || input.quantity() < 0 || input.quantity() > 99 || flavor.length() > 160)
            throw bad("每项菜品数量须在 0 到 99 之间，口味最多 160 个字符");
        CartLine line = input.quantity() == 0 ? new CartLine(input.itemId(), 0, "", 0, 0, flavor)
                : quote(input.itemId(), input.quantity(), flavor);
        return tx.execute(status -> {
            store.lockCart(user);
            List<CartLine> current = store.cart(user);
            if (line.quantity() > 0) {
                checkShop(current, line.shopId());
                if (current.size() >= 50 && current.stream().noneMatch(row -> same(row, line)))
                    throw bad("购物车最多 50 项");
            }
            store.replaceLine(user, line);
            return store.cart(user);
        });
    }

    void clear(long user) {
        tx.executeWithoutResult(status -> {
            store.lockCart(user);
            store.jdbc().update("DELETE FROM cart_line WHERE user_id=?", user);
        });
    }

    List<CartLine> reorder(long user, Header order) {
        List<CartLine> refreshed = store.lines(order.id()).stream()
                .map(l -> quote(l.itemId(), l.quantity(), l.flavor())).toList();
        return tx.execute(status -> {
            store.lockCart(user);
            List<CartLine> current = store.cart(user);
            checkShop(current, order.shopId());
            for (CartLine line : refreshed) {
                int qty = line.quantity()
                        + current.stream().filter(r -> same(r, line)).mapToInt(CartLine::quantity).sum();
                if (qty > 99)
                    throw bad("合并后的菜品数量超过 99 份");
                store.replaceLine(user, new CartLine(line.itemId(), line.shopId(), line.name(), line.priceCents(),
                        qty, line.flavor()));
            }
            List<CartLine> result = store.cart(user);
            if (result.size() > 50)
                throw bad("购物车最多 50 项");
            return result;
        });
    }

    private static boolean same(CartLine a, CartLine b) {
        return a.itemId() == b.itemId() && a.flavor().equals(b.flavor());
    }

    private static void checkShop(List<CartLine> lines, long shop) {
        if (lines.stream().anyMatch(l -> l.shopId() != shop))
            throw conflict("请先清空其他档口的购物车");
    }

    private CartLine quote(long id, int qty, String flavor) {
        MenuItem item;
        try {
            item = menu.item(id);
        } catch (FeignException e) {
            throw remote(e, "菜品");
        }
        if (!item.onSale())
            throw conflict("菜品已停售");
        List<Choice> groups = item.flavors() == null ? List.of() : item.flavors();
        List<String> options = flavor.isEmpty() ? List.of() : List.of(flavor.split(" / ", -1));
        if (groups.size() != options.size())
            throw bad("请选择菜品口味");
        for (int i = 0; i < groups.size(); i++) {
            if (!groups.get(i).options().contains(options.get(i)))
                throw bad("所选口味不可用");
        }
        return new CartLine(id, item.shopId(), item.name(), item.priceCents(), qty, flavor);
    }
}
