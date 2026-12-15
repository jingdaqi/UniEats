package io.unieats.order.wxpay;

import com.wechat.pay.java.core.RSAPublicKeyConfig;
import com.wechat.pay.java.core.exception.ServiceException;
import com.wechat.pay.java.core.notification.*;
import com.wechat.pay.java.service.payments.jsapi.JsapiServiceExtension;
import com.wechat.pay.java.service.payments.jsapi.model.*;
import com.wechat.pay.java.service.payments.model.Transaction;
import com.wechat.pay.java.service.refund.RefundService;
import com.wechat.pay.java.service.refund.model.*;
import java.util.Map;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;
import org.springframework.web.client.*;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

@Service
public class WechatPay {
    private final String appId, merchantId, notifyUrl;
    private final JsapiServiceExtension payments;
    private final RefundService refunds;
    private final NotificationParser parser;
    private final RestClient users;

    public WechatPay(Environment env, RestClient.Builder builder) {
        this.appId = env.getProperty("WX_APP_ID", "");
        this.merchantId = env.getProperty("WX_MERCHANT_ID", "");
        this.notifyUrl = env.getProperty("WX_NOTIFY_URL", "");
        this.users = builder.baseUrl(env.getProperty("USER_URL", "http://127.0.0.1:8101"))
                .defaultHeader("X-Service-Key", env.getRequiredProperty("SERVICE_KEY")).build();
        if (env.getProperty("WX_PAY_ENABLED", Boolean.class, false)) {
            if (env.getProperty("DEMO_PAYMENT", Boolean.class, false) || appId.isBlank() || merchantId.isBlank()
                    || !notifyUrl.startsWith("https://"))
                throw new IllegalStateException("微信支付需要商户配置、HTTPS 回调地址并关闭演示支付");
            var config = new RSAPublicKeyConfig.Builder().merchantId(merchantId)
                    .privateKeyFromPath(env.getRequiredProperty("WX_PRIVATE_KEY_PATH"))
                    .merchantSerialNumber(env.getRequiredProperty("WX_CERT_SERIAL"))
                    .publicKeyId(env.getRequiredProperty("WX_PUBLIC_KEY_ID"))
                    .publicKeyFromPath(env.getRequiredProperty("WX_PUBLIC_KEY_PATH"))
                    .apiV3Key(env.getRequiredProperty("WX_API_V3_KEY")).build();
            this.payments = new JsapiServiceExtension.Builder().config(config).build();
            this.refunds = new RefundService.Builder().config(config).build();
            this.parser = new NotificationParser(config);
        } else {
            this.payments = null;
            this.refunds = null;
            this.parser = null;
        }
    }

    private void enabled() {
        if (payments == null)
            throw new ResponseStatusException(SERVICE_UNAVAILABLE, "微信支付尚未配置");
    }

    private record Identity(String openid) {
    }

    public Map<String, String> prepay(String orderId, long userId, long totalCents) {
        enabled();
        if (totalCents <= 0 || totalCents > Integer.MAX_VALUE)
            throw new ResponseStatusException(BAD_REQUEST, "金额超出范围");
        Identity identity;
        try {
            identity = users.get().uri("/internal/users/{id}/openid", userId).retrieve().body(Identity.class);
        } catch (RestClientResponseException ex) {
            if (ex.getStatusCode().value() == 409)
                throw new ResponseStatusException(CONFLICT, "请使用微信小程序登录后支付");
            throw new ResponseStatusException(BAD_GATEWAY, "无法获取微信用户身份");
        }
        if (identity == null || identity.openid() == null)
            throw new ResponseStatusException(CONFLICT, "缺少微信登录身份");
        var amount = new com.wechat.pay.java.service.payments.jsapi.model.Amount();
        amount.setCurrency("CNY");
        amount.setTotal((int) totalCents);
        var payer = new Payer();
        payer.setOpenid(identity.openid());
        var req = new PrepayRequest();
        req.setAppid(appId);
        req.setMchid(merchantId);
        req.setDescription("UniEats 校园点餐");
        req.setOutTradeNo(orderId);
        req.setPayer(payer);
        req.setAmount(amount);
        req.setNotifyUrl(notifyUrl);
        PrepayWithRequestPaymentResponse reply;
        try {
            reply = payments.prepayWithRequestPayment(req);
        } catch (RuntimeException ex) {
            throw new ResponseStatusException(BAD_GATEWAY, "微信预支付请求未成功");
        }
        return Map.of("timeStamp", reply.getTimeStamp(), "nonceStr", reply.getNonceStr(), "package",
                reply.getPackageVal(), "signType", reply.getSignType(), "paySign", reply.getPaySign());
    }

    public Transaction verify(RequestParam request) {
        enabled();
        Transaction tx;
        try {
            tx = parser.parse(request, Transaction.class);
        } catch (RuntimeException ex) {
            throw new ResponseStatusException(UNAUTHORIZED, "微信支付通知验签失败");
        }
        if (!merchantId.equals(tx.getMchid()) || !appId.equals(tx.getAppid())
                || tx.getTradeState() != Transaction.TradeStateEnum.SUCCESS
                || tx.getTradeType() != Transaction.TradeTypeEnum.JSAPI || tx.getAmount() == null
                || !"CNY".equals(tx.getAmount().getCurrency()) || tx.getAmount().getTotal() == null
                || tx.getAmount().getTotal() <= 0 || tx.getOutTradeNo() == null
                || !tx.getOutTradeNo().matches("[a-f0-9]{32}") || tx.getTransactionId() == null
                || tx.getTransactionId().isBlank())
            throw new ResponseStatusException(BAD_REQUEST, "微信商户信息或交易状态不符");
        return tx;
    }

    public void refund(String orderId, long totalCents) {
        enabled();
        String id = "R" + orderId;
        var query = new QueryByOutRefundNoRequest();
        query.setOutRefundNo(id);
        Refund refund;
        try {
            refund = refunds.queryByOutRefundNo(query);
        } catch (ServiceException ex) {
            if (!"RESOURCE_NOT_EXISTS".equals(ex.getErrorCode()) && !"REFUND_NOT_EXIST".equals(ex.getErrorCode()))
                throw new IllegalStateException("微信退款查询失败");
            var amount = new AmountReq();
            amount.setRefund(totalCents);
            amount.setTotal(totalCents);
            amount.setCurrency("CNY");
            var create = new CreateRequest();
            create.setOutTradeNo(orderId);
            create.setOutRefundNo(id);
            create.setReason("UniEats 订单已取消");
            create.setAmount(amount);
            refund = refunds.create(create);
        }
        if (refund.getStatus() != Status.SUCCESS || !orderId.equals(refund.getOutTradeNo())
                || !id.equals(refund.getOutRefundNo()) || refund.getAmount() == null
                || !Long.valueOf(totalCents).equals(refund.getAmount().getRefund()))
            throw new IllegalStateException("微信退款尚未确认，请稍后重试");
    }
}
