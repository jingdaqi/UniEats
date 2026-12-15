# UniEats

[![CI](https://github.com/jingdaqi/UniEats/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/jingdaqi/UniEats/actions/workflows/ci.yml)

UniEats is a campus food ordering system. Students order from a canteen stall on the web or through a WeChat Mini Program. Stall staff receive new orders in real time, manage stock and track sales in a React dashboard.

[Local demo](#local-demo) · [Architecture](#architecture) · [AWS EC2](#aws-ec2-deployment) · [Tests](#tests) · [Benchmarks](#benchmarks) · [Mini Program](miniprogram/README.md)

The [sample menu](scripts/demo/menu.sql) at Campus Kitchen includes 12 individual items and 4 meal deals. The screenshots use fictional customers, synthetic orders and simulated payments.

<p align="center">
  <a href="docs/images/sign-in.jpg"><img width="35.9%" src="docs/images/sign-in.jpg" alt="UniEats sign-in page with student and merchant demo accounts"></a>
  <a href="docs/images/student-menu.jpg"><img width="62%" src="docs/images/student-menu.jpg" alt="Campus Kitchen menu and a ¥38 cart with beef noodles, jasmine tea and dumplings for delivery to Maple Hall"></a>
</p>

![Merchant dashboard with 30 days of revenue, a breakdown of 3,329 sample orders and the ten best-selling items](docs/images/monthly-sales.jpg)

The web app and Mini Program support English and Simplified Chinese. Select **English** or **中文** to switch languages without leaving the current page. Each device remembers the selection. Prices stay in Chinese yuan, and customer notes and custom menu entries keep their original wording.

## Local demo

The [development script](scripts/dev.sh) requires macOS or Linux with JDK 17, Maven 3.9, Node.js 22.12 or later, npm, Redis 7 or later (server and CLI), Bash, curl and OpenSSL.

```sh
git clone https://github.com/jingdaqi/UniEats.git
cd UniEats
./scripts/dev.sh --sample
```

Open [127.0.0.1:5174](http://127.0.0.1:5174) in two browser windows. Each tab keeps its own session. The three local accounts share the demo password `UniEats123!`.

| Username | Role | Access |
| --- | --- | --- |
| `student` | Student | Both stalls, personal addresses and orders |
| `merchant` | First stall owner | First stall's menu, staff, orders and reports |
| `merchant2` | Second stall owner | Second stall's menu, staff, orders and reports |

The [sample environment](docs/running.md#sample-data) starts with 30 days of orders and a student cart. Press `Ctrl+C` to stop it and discard its temporary data. For a persistent workspace, run `./scripts/dev.sh` without arguments and open [127.0.0.1:5173](http://127.0.0.1:5173). That mode keeps databases and logs under `.local/`.

### Place an order

1. Sign in as `merchant` in one window. Open **Orders** and select **Enable order alerts**.
2. Sign in as `student` in the other window. Review the cart at **Canteen 1 · Campus Kitchen** and the delivery address at Maple Hall.
3. Select **Place order**, then **Simulate payment** in the order details. No money changes hands.
4. Accept the new order in the merchant window, start delivery and mark it complete. The student can follow each status change under **My orders**.

### Sales reports

The daily view below shows **128 orders**. Of those, 116 are complete, 5 are cancelled and 7 remain open. Only completed orders count toward revenue and item sales. At an average of **¥23.00** per completed order, revenue totals **¥2,668.00**.

![Daily report with a 90.6% completion rate, 32 first-time customers and teriyaki chicken rice leading sales at 26 portions](docs/images/merchant-dashboard.jpg)

Select **Last 7 days** or **Last 30 days** to compare daily revenue, order counts and first-time customers. **Export to Excel** uses the selected period and interface language. Both the dashboard and the spreadsheet group orders by creation date in `Asia/Shanghai`.

## Architecture

![React and WeChat clients connect through Spring Cloud Gateway to four Spring Boot services. Orders calls Menu, Users and Notifications. Menu and Notifications share Redis.](docs/images/architecture.svg)

[Spring Cloud Gateway](gateway/) routes HTTP requests and WebSocket connections. The gateway and downstream services validate JWTs on protected routes. Each service owns its data, with one H2 file per service locally or four separate databases and accounts on a single MySQL 8.4 instance in Compose.

The [order service](order-service/) uses OpenFeign to look up delivery addresses, reserve stock and send notifications. The [web app](web/) connects through Vite locally and Nginx in Compose. The [Mini Program](miniprogram/) connects directly to the gateway.

### What happens at checkout

- **Duplicate submissions.** A student ID and request ID uniquely identify a checkout. Retries return the existing order. The order stores a snapshot of the delivery address, items and prices so later menu edits leave the receipt intact.
- **The last portion.** The [menu service](menu-service/src/main/java/io/unieats/menu/ReservationService.java) acquires Redis locks in a consistent order, then checks prices, availability and stock in a database transaction. A meal deal reserves both the bundle and its component dishes. Cancellation releases each reservation at most once.
- **Interrupted requests.** A [recovery worker](order-service/src/main/java/io/unieats/order/RecoveryWorker.java) retries pending reservations and processes a transactional outbox for stock releases, refunds and notifications. Orders still processing or awaiting payment expire after 15 minutes. Orders in delivery automatically complete after two hours.
- **Live updates.** Merchants receive alerts for paid orders and customer reminders. Students see when a stall accepts, dispatches, completes or cancels an order. The [notification service](notification-service/) saves each event in an inbox and uses Redis Pub/Sub to reach the instance holding the recipient's WebSocket connection. Single-use connection tickets expire after 30 seconds. Both clients discard duplicate events by ID.

## AWS EC2 deployment

UniEats was deployed on a single AWS EC2 instance using [Docker Compose](compose.yaml). The eight containers ran Nginx, Spring Cloud Gateway, four Spring Boot services, MySQL and Redis.

[Nginx](deploy/nginx.conf) served the React app and acted as a reverse proxy for Spring Cloud Gateway. It forwarded requests under `/api/` and `/media/` and handled WebSocket upgrades at `/ws` for real-time order notifications. Only the Nginx container published a host port. The [EC2 guide](docs/running.md#aws-ec2) covers network access and health checks.

## Tests

[GitHub Actions](.github/workflows/ci.yml) runs the Java tests with Redis, builds the React app and checks Mini Program syntax on every push and pull request. The integration job starts a fresh Docker Compose stack on a Linux runner and exercises the ordering workflow through Nginx with simulated payments.

```sh
mvn clean verify
(cd web && npm ci && npm run build)
```

The Java suite covers menu cache round trips and recovery from damaged entries, stock reservations, order transitions, recovery and signed WeChat Pay callbacks. The callback tests use temporary keys. The [end-to-end test](scripts/smoke.mjs) runs through a live demo gateway and creates test accounts and orders that remain in the database. Use a separate data directory for a disposable run.

```sh
UNIEATS_STATE_DIR="$(mktemp -d)" ./scripts/dev.sh
```

With the demo running, execute the following command in another terminal from the repository root.

```sh
node scripts/smoke.mjs http://127.0.0.1:8080
```

The test has two students compete for the last portion. It also checks duplicate requests, cancellation and stock recovery, stall isolation, targeted WebSocket delivery and Excel export.

## Benchmarks

| Experiment | Workload | Result |
| --- | --- | --- |
| [Menu cache memory](menu-service/benchmarks/README.md) | 20 stalls, 1,280 dishes | Per-stall hashes with compact JSON rows used **52.35% less memory on macOS** and **51.07% less on Linux** than per-record strings with named JSON. Keys fell from 1,320 to 20 (**98.48%**). |
| [Order history](order-service/bench/README.md) | MySQL 5.7.44, 40,000 orders, 80,000 line items | Mean query time fell from 7.571 ms to 0.476 ms across 60 warm-cache reads after removing a join, narrowing the projection and adding a composite index. |

Both experiments use synthetic data. The linked reports describe the fixtures, measurement methods and reproduction commands.

## Payments

The local demo simulates payments. The Mini Program integrates with WeChat Pay and requires [merchant credentials and an HTTPS callback](docs/running.md#wechat-pay). Live payments, refunds and physical device testing are outside the CI suite.

## References

The ordering workflow draws on the [Sky Takeout course outline](https://sh.itcast.cn/news/20230704/1725460472.shtml). The payment integration uses the [official WeChat Pay Java SDK](https://github.com/wechatpay-apiv3/wechatpay-java).
