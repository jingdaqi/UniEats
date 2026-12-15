package io.unieats.order;

import java.util.List;
import java.time.Instant;

public final class Contracts {
    private Contracts() {
    }

    public record CartInput(long itemId, int quantity, String flavor) {
    }

    public record Checkout(long addressId, String requestId, String note, Integer utensils, Instant deliveryAt,
            Long expectedPackagingFeeCents, Long expectedDeliveryFeeCents) {
    }

    public record Fees(long packagingFeeCents, long deliveryFeeCents) {
        public Fees {
            if (packagingFeeCents < 0 || deliveryFeeCents < 0 || packagingFeeCents > 100000
                    || deliveryFeeCents > 100000)
                throw new IllegalArgumentException("订单费用配置超出范围");
        }

        void confirm(Checkout input) {
            long packing = input.expectedPackagingFeeCents() == null ? 0 : input.expectedPackagingFeeCents();
            long delivery = input.expectedDeliveryFeeCents() == null ? 0 : input.expectedDeliveryFeeCents();
            if (packing != packagingFeeCents || delivery != deliveryFeeCents)
                throw OrderErrors.conflict("打包费或配送费已更新，请刷新购物车并确认金额");
        }
    }

    public record Delivery(long merchandiseCents, Fees fees, int utensils, long slotMs) {
    }

    public record Action(String reason) {
    }

    public record Line(long itemId, String name, long priceCents, int quantity, String flavor) {
    }

    public record CartLine(long itemId, long shopId, String name, long priceCents, int quantity, String flavor) {
    }

    public record Address(long id, String name, String phone, String detail, Double latitude, Double longitude) {
    }

    public record Choice(String name, List<String> options) {
    }

    public record MenuItem(long id, long shopId, String name, long priceCents, boolean onSale, List<Choice> flavors) {
    }

    public record ReserveLine(long itemId, int quantity, String flavor, long expectedUnitPriceCents) {
    }

    public record Reservation(long shopId, List<ReserveLine> lines, long expectedTotalCents) {
    }

    public record Reserved(String orderId, long shopId, long totalCents) {
    }

    public record Notice(String eventId, long shopId, long userId, String orderId, String kind, String status,
            boolean toMerchant, boolean toStudent) {
    }

    public record Header(String id, long userId, long shopId, long addressId, String recipient, String phone,
            String deliveryAddress, String note, long totalCents, String status, String reason, long createdMs,
            long updatedMs, String paymentMethod, long reminderMs) {
    }
}
