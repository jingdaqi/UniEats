package io.unieats.order;

import org.springframework.stereotype.Service;

/** Called only after the provider's signature and decrypted merchant metadata have been verified. */
@Service
public class PaymentEvents {
    private final OrderLifecycle orders;

    PaymentEvents(OrderLifecycle orders) {
        this.orders = orders;
    }

    public void paid(String orderId, long amountCents, String providerTxnId) {
        orders.providerPaid(orderId, amountCents, providerTxnId);
    }
}
