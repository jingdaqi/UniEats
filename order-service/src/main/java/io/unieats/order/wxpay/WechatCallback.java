package io.unieats.order.wxpay;

import com.wechat.pay.java.core.notification.RequestParam;
import io.unieats.order.PaymentEvents;
import java.time.Instant;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

@RestController
public class WechatCallback {
    private final WechatPay provider;
    private final PaymentEvents events;

    WechatCallback(WechatPay provider, PaymentEvents events) {
        this.provider = provider;
        this.events = events;
    }

    @PostMapping("/api/orders/payments/wechat/notify")
    @ResponseStatus(NO_CONTENT)
    void accept(@RequestHeader("Wechatpay-Timestamp") long timestamp, @RequestHeader("Wechatpay-Nonce") String nonce,
            @RequestHeader("Wechatpay-Serial") String serial, @RequestHeader("Wechatpay-Signature") String signature,
            @RequestBody String body) {
        long now = Instant.now().getEpochSecond();
        if (timestamp < now - 300 || timestamp > now + 300)
            throw new ResponseStatusException(UNAUTHORIZED, "通知时间已失效");
        var request = new RequestParam.Builder().serialNumber(serial).nonce(nonce).signature(signature)
                .timestamp(Long.toString(timestamp)).body(body).build();
        var tx = provider.verify(request);
        events.paid(tx.getOutTradeNo(), tx.getAmount().getTotal(), tx.getTransactionId());
    }
}
