package io.unieats.menu;

import java.util.List;

public final class MenuTypes {
    private MenuTypes() {
    }

    public record Shop(long id, String name, boolean open) {
    }

    public record Category(long id, String name, int sortOrder, boolean enabled) {
    }

    public record Flavor(String name, List<String> options) {
    }

    public record Component(long itemId, int quantity) {
    }

    public record Item(long id, long shopId, long categoryId, String type, String name, String description,
            String imageUrl, long priceCents, int stock, boolean onSale, List<Flavor> flavors,
            List<Component> components) {
        Item withComponents(List<Component> parts) {
            return new Item(id, shopId, categoryId, type, name, description, imageUrl, priceCents, stock, onSale,
                    flavors, parts);
        }

        Item withStock(int available) {
            return new Item(id, shopId, categoryId, type, name, description, imageUrl, priceCents, available, onSale,
                    flavors, components);
        }
    }

    public record Catalog(Shop shop, List<Category> categories, List<Item> items) {
    }

    public record CategoryInput(String name, Integer sortOrder, Boolean enabled) {
    }

    public record ItemInput(Long categoryId, String type, String name, String description, String imageUrl,
            Long priceCents, Integer stock, Boolean onSale, List<Flavor> flavors, List<Component> components) {
    }

    public record Line(long itemId, int quantity, String flavor, Long expectedUnitPriceCents) {
        public Line(long itemId, int quantity, String flavor) {
            this(itemId, quantity, flavor, null);
        }
    }

    public record ReservationInput(long shopId, List<Line> lines, Long expectedTotalCents) {
    }

    public record ReceiptLine(long itemId, String name, int quantity, long unitPriceCents, String flavor) {
    }

    public record Receipt(String orderId, long shopId, long totalCents, List<ReceiptLine> lines) {
    }
}
