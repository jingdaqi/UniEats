# UniEats WeChat Mini Program

Students can browse campus stalls, place orders, manage delivery addresses and track order status. The Mini Program shares student accounts and order history with the web client.

## Language

The first launch follows the WeChat interface language. Chinese locales use Simplified Chinese and other locales use English. The language button on each page switches between English and 中文. The selection persists on the device across sign-ins. Switching languages preserves the current cart, menu options, address edits and order details. The built-in catalog has English labels. Merchant-entered menu text and customer notes retain their original wording.

## Local demo

1. Run `./scripts/dev.sh` from the repository root. The [local launcher](../scripts/dev.sh) starts the gateway at `http://127.0.0.1:8080` and enables demo accounts and simulated payments.
2. Import `miniprogram/` into WeChat DevTools and select **Try the demo account** (本地演示账号登录).
3. Add a delivery address and place an order. The default campus center is at latitude `31.23`, longitude `121.47`. The order service checks the delivery distance against these coordinates.
4. Open the pending order and select **模拟支付** (simulate payment). This updates the order without charging a WeChat account.

## Device configuration

| Location | Settings |
| --- | --- |
| [project.config.json](project.config.json) | Registered Mini Program AppID in `appid` and `setting.urlCheck` set to `true` |
| [config.js](config.js) | `demo` set to `false` and `baseUrl` set to an HTTPS gateway origin reachable from the device |
| WeChat console | Allowed HTTPS request and WSS socket domains for the gateway |
| User service | Matching `WX_APP_ID` and server-side `WX_APP_SECRET` |

The client derives the WebSocket URL from `baseUrl`. On a phone, `127.0.0.1` points to the phone itself.

## Account linking

Students with a web account can select **使用已有学生账号** (use an existing account) on first sign-in, then **登录并绑定微信** (sign in and link WeChat). This preserves their saved addresses and orders.

**微信登录** (WeChat sign-in) creates a student account if the WeChat identity has no matching account. Each student account can link to one WeChat identity and vice versa.

## WeChat Pay

Live payments require a linked WeChat identity and an order service configured with `DEMO_PAYMENT=false` and `WX_PAY_ENABLED=true`. The [order service](../order-service/src/main/java/io/unieats/order/wxpay/WechatPay.java) reads the merchant credentials and key files on the server. `WX_NOTIFY_URL` must point to the publicly reachable HTTPS endpoint `/api/orders/payments/wechat/notify`.

Selecting **微信支付** on a pending order opens `wx.requestPayment`. The order service marks the order as paid after verifying the payment callback. While visible, the orders page refreshes on WebSocket events and polls every 20 seconds.
