# Running UniEats

The [local demo](../README.md#local-demo) uses file-backed H2 databases and an isolated Redis process. [Docker Compose](../compose.yaml) uses MySQL and Redis containers with persistent volumes. The two environments have separate accounts and data.

## Local services

The [launcher](../scripts/dev.sh) checks that all required ports are free before it builds the Maven modules and the React app. The Vite server proxies `/api`, `/media` and `/ws` to the gateway. The Mini Program uses the gateway URL directly.

| Module | Local port | Debug port | Responsibilities |
| --- | ---: | ---: | --- |
| [Web](../web/) | 5173 | — | Student ordering and merchant dashboard |
| [Gateway](../gateway/) | 8080 | 9080 | JWT checks, HTTP routes, media and WebSocket proxy |
| [Users](../user-service/) | 8101 | 9101 | Accounts, linked WeChat identities, employees, addresses and image uploads |
| [Menu](../menu-service/) | 8102 | 9102 | Stall availability, dishes, options, meal deals and reservations |
| [Orders](../order-service/) | 8103 | 9103 | Carts, fulfillment, payments, refunds, order history and Excel reports |
| [Notifications](../notification-service/) | 8104 | 9104 | Connection tickets, WebSocket events and inboxes |
| Redis | 16379 | — | Menu cache, stock locks, socket tickets and Pub/Sub |

[Common](../common/) contains shared identity, token and database utilities. The root [pom.xml](../pom.xml) imports all six Java modules into a Maven IDE. Both the project SDK and Maven use Java 17.

To attach a JVM debugger, start the stack with debug listeners enabled on the loopback interface.

```sh
UNIEATS_DEBUG=true ./scripts/dev.sh
```

Connect a remote JVM debugger to `127.0.0.1` on the module's debug port. The launcher leaves debug ports closed by default.

### Storage and delivery

The standard launcher stores databases, uploaded images, local keys and logs under `.local/`. An absolute path in `UNIEATS_STATE_DIR` selects a different directory. The standard and sample environments use separate ports and can run side by side.

The order service uses integer amounts in fen, with 100 fen per yuan. `PACKAGING_FEE_CENTS` and `DELIVERY_FEE_CENTS` both default to zero. The delivery area defaults to a 5 km radius around `31.23, 121.47`. Its settings are `CAMPUS_LATITUDE`, `CAMPUS_LONGITUDE` and `CAMPUS_RADIUS_KM`.

The menu integration tests can use a separate Redis server. This example assumes a test instance is listening on port 6399.

```sh
TEST_MENU_REDIS=true TEST_MENU_REDIS_PORT=6399 mvn -pl menu-service -am test
```

## Sample data

`./scripts/dev.sh --sample` starts the [illustrated menu](../scripts/demo/art/) and a 30-day order history at [127.0.0.1:5174](http://127.0.0.1:5174). The sample gateway listens on port 18080, the four services on 18101–18104 and Redis on 16380. This mode always creates a fresh temporary directory, independent of `.local/` and `UNIEATS_STATE_DIR`. Stopping the launcher with `Ctrl+C` removes the temporary data.

The [seed script](../scripts/demo/seed.sh) loads the service schemas into empty H2 files. The [order generator](../scripts/demo/OrderHistory.java) builds orders from menu prices and item quantities for 600 fictional customers. Historical volume varies by weekday. The last day has a fixed mix of completed, cancelled and open orders, dated in the campus time zone.

After startup, the [sample setup](../scripts/demo/prepare.mjs) checks the reports, reserves stock for open orders through the menu service and fills the student cart through the gateway. The dashboard and Excel export read the same orders. The normal launcher and Docker Compose skip these steps.

## Docker Compose

Run these commands from the repository root with Docker Compose and OpenSSL installed.

```sh
./scripts/configure-compose.sh
docker compose config --quiet
docker compose up --build --wait --wait-timeout 300
docker compose logs -f gateway order-service
```

The [configuration script](../scripts/configure-compose.sh) creates a private `.env` file with random credentials and preserves any existing file. Nginx serves the web app at [127.0.0.1:8088](http://127.0.0.1:8088). Only the web container publishes a host port. MySQL, Redis and uploaded images use named volumes.

| Setting | Default behavior |
| --- | --- |
| `BOOTSTRAP_OWNER_PASSWORD`, `BOOTSTRAP_SECOND_OWNER_PASSWORD` | Initial passwords for `owner` and `owner2` respectively |
| `DEMO_ACCOUNTS`, `DEMO_PAYMENT` | Both disabled. Set both to `true` for an isolated demo and rebuild the web image to include its demo controls. |
| `WX_PAY_ENABLED` | Disabled until WeChat Pay is configured |
| `PUBLIC_BIND`, `HTTP_PORT` | `127.0.0.1` and `8088` |

The [MySQL initialization script](../deploy/init-db.sh) creates a database and account for each business service on first startup. Changing passwords in `.env` alone leaves existing database accounts unchanged.

## AWS EC2

The EC2 deployment used the [Compose stack](#docker-compose) on a single Linux instance. By default, Docker maps `127.0.0.1:8088` on the host to port 80 in the [Nginx container](../deploy/nginx.conf). The gateway, application services, MySQL and Redis have no published ports.

### Health checks

Run these checks from the repository root on the instance after Compose starts.

```sh
docker compose ps
curl -fsS http://127.0.0.1:8088/health
```

The container list shows the health of all eight containers. The HTTP check goes through Nginx to [Spring Cloud Gateway](../gateway/src/main/java/io/unieats/gateway/GatewayApplication.java). A healthy gateway returns `{"service":"gateway","status":"up"}`.

### Network access

For private access, restrict SSH to trusted source addresses in the EC2 security group. With `unieats-ec2` configured as an SSH host alias, this command forwards [127.0.0.1:18088](http://127.0.0.1:18088) on the client to Nginx on the instance.

```sh
ssh -N -L 127.0.0.1:18088:127.0.0.1:8088 unieats-ec2
```

For public access, a TLS reverse proxy on the host can forward HTTPS traffic to `127.0.0.1:8088`. It must forward the WebSocket upgrade headers for `/ws`. Only the HTTPS listener needs public ingress. Keep the demo accounts and simulated payments disabled on public endpoints.

## WeChat Pay

The local development script always enables simulated payment and disables live payment. Live JSAPI transactions use the [Mini Program](../miniprogram/README.md#device-configuration), a linked WeChat account and the [payment service](../order-service/src/main/java/io/unieats/order/wxpay/WechatPay.java).

| Component | Configuration |
| --- | --- |
| User service | `WX_APP_ID` and `WX_APP_SECRET` for WeChat sign-in |
| Order service | `DEMO_PAYMENT=false`, `WX_PAY_ENABLED=true`, `WX_APP_ID`, `WX_MERCHANT_ID`, `WX_CERT_SERIAL`, `WX_PUBLIC_KEY_ID` and `WX_API_V3_KEY` |
| Payment callback | `WX_NOTIFY_URL` set to a public HTTPS URL ending in `/api/orders/payments/wechat/notify` |
| Key files | `WX_PRIVATE_KEY_PATH` for the merchant's private key and `WX_PUBLIC_KEY_PATH` for the WeChat Pay public key |

Compose mounts `secrets/apiclient_key.pem` and `secrets/wechatpay_public.pem` read-only under `/srv/secrets/`. The order service runs as UID 10001 and needs read access to both files. Credentials and private keys belong outside version control.

The server verifies the callback signature and decrypts the message before checking the merchant, app, transaction state, currency, order ID and amount. Refund retries reuse the same merchant refund ID so the worker can query an earlier attempt's outcome.
