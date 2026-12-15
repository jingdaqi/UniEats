package io.unieats.order;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.unieats.common.Actor;
import io.unieats.common.Tokens;
import io.unieats.order.wxpay.WechatPay;
import java.io.ByteArrayInputStream;
import java.util.List;
import java.util.concurrent.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import static io.unieats.order.Contracts.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = { "DB_URL=jdbc:h2:mem:orders_test;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
        "SERVICE_KEY=integration-service-key-requires-thirty-two-bytes",
        "JWT_SECRET=integration-jwt-secret-requires-thirty-two-bytes", "DEMO_PAYMENT=true", "PACKAGING_FEE_CENTS=100",
        "DELIVERY_FEE_CENTS=250", "unieats.work-delay=3600000" })
@AutoConfigureMockMvc
class OrderingTest {
    @Autowired
    MockMvc mvc;
    @Autowired
    Tokens tokens;
    @Autowired
    ObjectMapper json;
    @Autowired
    OrdersDb store;
    @Autowired
    RecoveryWorker worker;
    @Autowired
    PaymentEvents payments;
    @MockitoBean
    MenuClient menu;
    @MockitoBean
    UserClient users;
    @MockitoBean
    NoticeClient notices;
    @MockitoBean
    WechatPay wechat;
    Actor student = new Actor(12, "STUDENT", 0), merchant = new Actor(22, "MERCHANT", 1);

    @BeforeEach
    void setup() {
        for (String table : List.of("order_outbox", "order_delivery", "order_item", "food_order", "cart_line",
                "cart_owner"))
            store.jdbc().update("DELETE FROM " + table);
        when(menu.item(3)).thenReturn(new MenuItem(3, 1, "葱油拌面", 1590, true, List.of()));
        when(menu.item(4)).thenReturn(new MenuItem(4, 2, "豆花", 700, true, List.of()));
        when(users.address(12, 1)).thenReturn(new Address(1, "张同学", "12345678901", "第一宿舍", 31.23, 121.47));
        when(menu.reserve(anyString(), any())).thenAnswer(call -> {
            Reservation r = call.getArgument(1);
            return new Reserved(call.getArgument(0), r.shopId(), r.expectedTotalCents());
        });
    }

    private MockHttpServletRequestBuilder auth(MockHttpServletRequestBuilder req, Actor a) {
        return req.header("Authorization", "Bearer " + tokens.issue(a)).contentType(MediaType.APPLICATION_JSON);
    }

    private JsonNode ok(MockHttpServletRequestBuilder req, Actor a) throws Exception {
        byte[] bytes = mvc.perform(auth(req, a)).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsByteArray();
        return json.readTree(bytes);
    }

    private void basket() throws Exception {
        ok(put("/api/orders/cart").content("{\"itemId\":3,\"quantity\":2}"), student);
    }

    private JsonNode checkout(String key) throws Exception {
        return ok(
                post("/api/orders/checkout").content(json.writeValueAsString(java.util.Map.of("addressId", 1,
                        "requestId", key, "expectedPackagingFeeCents", 100, "expectedDeliveryFeeCents", 250))),
                student);
    }

    private JsonNode act(String id, String action, Actor actor) throws Exception {
        return ok(post("/api/orders/" + id + "/actions/" + action), actor);
    }

    @Test
    void orderThroughFulfillmentAndReport() throws Exception {
        basket();
        var order = checkout("first");
        String id = order.get("id").asText();
        assertThat(order.get("status").asText()).isEqualTo("PENDING_PAYMENT");
        assertThat(order.get("totalCents").asLong()).isEqualTo(3530);
        assertThat(checkout("first").get("id").asText()).isEqualTo(id);
        mvc.perform(auth(get("/api/orders/" + id), new Actor(13, "STUDENT", 0))).andExpect(status().isNotFound());
        mvc.perform(auth(post("/api/orders/" + id + "/actions/accept"), new Actor(10, "MERCHANT", 2)))
                .andExpect(status().isNotFound());
        assertThat(act(id, "pay", student).get("status").asText()).isEqualTo("PAID");
        act(id, "remind", student);
        act(id, "accept", merchant);
        act(id, "dispatch", merchant);
        act(id, "complete", merchant);
        var history = ok(get("/api/orders"), student);
        assertThat(history.at("/items/0/status").asText()).isEqualTo("COMPLETED");
        var report = ok(get("/api/orders/reports?days=1"), merchant);
        assertThat(report.at("/summary/revenueCents").asLong()).isEqualTo(3530);
        assertThat(report.at("/top/0/name").asText()).isEqualTo("葱油拌面");
        assertThat(report.at("/top/0/quantity").asLong()).isEqualTo(2);
        var xlsx = mvc.perform(auth(get("/api/orders/reports/export"), merchant)).andExpect(status().isOk())
                .andReturn().getResponse();
        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(xlsx.getContentAsByteArray()))) {
            assertThat(wb.getNumberOfSheets()).isEqualTo(3);
            assertThat(wb.getSheetName(0)).isEqualTo("每日经营");
            assertThat(wb.getSheet("经营概况").getRow(1).getCell(1).getNumericCellValue()).isEqualTo(35.30);
        }
        var en = mvc.perform(auth(get("/api/orders/reports/export?lang=en&days=1"), merchant))
                .andExpect(status().isOk()).andReturn().getResponse();
        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(en.getContentAsByteArray()))) {
            assertThat(wb.getNumberOfSheets()).isEqualTo(3);
            assertThat(wb.getSheet("Daily sales").getRow(0).getCell(1).getStringCellValue()).isEqualTo("Revenue (CNY)");
            assertThat(wb.getSheet("Top 10 items").getRow(1).getCell(0).getStringCellValue()).isEqualTo("葱油拌面");
            assertThat(wb.getSheet("Overview").getRow(1).getCell(1).getNumericCellValue()).isEqualTo(35.30);
        }
        assertThat(act(id, "reorder", student).get(0).get("quantity").asInt()).isEqualTo(2);
        for (int i = 0; i < 6; i++)
            worker.recover();
        verify(notices).send(argThat(n -> n.kind().equals("NEW_ORDER") && n.toMerchant() && n.toStudent()));
        verify(notices).send(argThat(n -> n.kind().equals("REMINDER") && n.toMerchant() && !n.toStudent()));
        verify(menu, never()).release(anyString());
    }

    @Test
    void overlappingCheckoutsReuseOneOrderAndCancellationReleasesOnce() throws Exception {
        basket();
        var pool = Executors.newFixedThreadPool(2);
        try {
            var a = pool.submit(() -> checkout("simultaneous"));
            var b = pool.submit(() -> checkout("simultaneous"));
            String id = a.get(10, TimeUnit.SECONDS).get("id").asText();
            assertThat(b.get(10, TimeUnit.SECONDS).get("id").asText()).isEqualTo(id);
            assertThat(store.jdbc().queryForObject("SELECT COUNT(*) FROM food_order", Long.class)).isOne();
            act(id, "cancel", student);
            act(id, "cancel", student);
            worker.recover();
            worker.recover();
            verify(menu, times(1)).release(id);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void handlesExpiredPaymentCallbackWithSingleRefund() throws Exception {
        basket();
        String id = checkout("expired").get("id").asText();
        store.jdbc().update("UPDATE food_order SET payment_method='WECHAT_PENDING',created_ms=0 WHERE id=?", id);
        worker.recover();
        assertThat(store.find(id, false).status()).isEqualTo("CANCELLED");
        payments.paid(id, 3530, "provider-id");
        payments.paid(id, 3530, "provider-id");
        assertThatThrownBy(() -> payments.paid(id, 1, "wrong-id")).isInstanceOf(RuntimeException.class);
        worker.recover();
        worker.recover();
        verify(wechat, times(1)).refund(id, 3530);
        assertThat(ok(get("/api/orders/" + id), student).get("refundStatus").asText()).isEqualTo("SUCCEEDED");
    }

    @Test
    void rejectedAddressOrCrossShopBasketPreservesCart() throws Exception {
        basket();
        mvc.perform(auth(put("/api/orders/cart").content("{\"itemId\":4,\"quantity\":1}"), student))
                .andExpect(status().isConflict());
        when(users.address(12, 2)).thenReturn(new Address(2, "张同学", "123", "远处", 40.0, 110.0));
        mvc.perform(auth(post("/api/orders/checkout").content("{\"addressId\":2,\"requestId\":\"bad\"}"), student))
                .andExpect(status().isBadRequest());
        assertThat(ok(get("/api/orders/cart"), student)).hasSize(1);
    }

    @Test
    void uncertainInventoryResponseRecoversWithoutSecondOrder() throws Exception {
        basket();
        var request = feign.Request.create(feign.Request.HttpMethod.POST, "http://menu/reserve", java.util.Map.of(),
                new byte[0], java.nio.charset.StandardCharsets.UTF_8, null);
        var failure = feign.FeignException.errorStatus("reserve", feign.Response.builder().request(request)
                .status(503).reason("Retry").headers(java.util.Map.of()).build());
        doThrow(failure).doAnswer(call -> {
            Reservation r = call.getArgument(1);
            return new Reserved(call.getArgument(0), r.shopId(), r.expectedTotalCents());
        }).when(menu).reserve(anyString(), any());
        var waiting = checkout("retry-stock");
        String id = waiting.get("id").asText();
        assertThat(waiting.get("status").asText()).isEqualTo("PROCESSING");
        store.jdbc().update("UPDATE food_order SET next_reserve_ms=0 WHERE id=?", id);
        worker.recover();
        var recovered = checkout("retry-stock");
        assertThat(recovered.get("id").asText()).isEqualTo(id);
        assertThat(recovered.get("status").asText()).isEqualTo("PENDING_PAYMENT");
        verify(menu, times(2)).reserve(eq(id), argThat(r -> r.lines().get(0).expectedUnitPriceCents() == 1590));
    }

    @Test
    void cancelledDuringReservationCannotReturnToPayableState() throws Exception {
        basket();
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch finish = new CountDownLatch(1);
        doAnswer(call -> {
            entered.countDown();
            if (!finish.await(5, TimeUnit.SECONDS))
                throw new IllegalStateException("reservation stalled");
            return new Reserved(call.getArgument(0), 1, 3180);
        }).when(menu).reserve(anyString(), any());
        var executor = Executors.newSingleThreadExecutor();
        try {
            var pending = executor.submit(() -> checkout("in-flight"));
            assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();
            String id = store.byRequest(12, "in-flight").orElseThrow().id();
            act(id, "cancel", student);
            worker.recover();
            finish.countDown();
            assertThat(pending.get(5, TimeUnit.SECONDS).get("status").asText()).isEqualTo("CANCELLED");
            verify(menu).release(id);
        } finally {
            finish.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    void delayedNoticeRetriesBeforeLaterStatusForSameOrder() throws Exception {
        basket();
        String id = checkout("notice-retry").get("id").asText();
        act(id, "pay", student);
        act(id, "accept", merchant);
        doThrow(new IllegalStateException("offline")).doNothing().when(notices)
                .send(argThat(n -> n.kind().equals("NEW_ORDER")));
        worker.recover();
        worker.recover();
        verify(notices, never()).send(argThat(n -> "ACCEPTED".equals(n.status())));
        store.jdbc().update("UPDATE order_outbox SET available_ms=0 WHERE order_id=?", id);
        worker.recover();
        worker.recover();
        verify(notices, times(2)).send(argThat(n -> n.kind().equals("NEW_ORDER")));
        verify(notices).send(argThat(n -> "ACCEPTED".equals(n.status())));
        assertThat(store.jdbc().queryForObject("SELECT COUNT(*) FROM order_outbox", Long.class)).isZero();
    }

    @Test
    void oversizedCheckoutPreservesCartAndDoesNotReserveStock() throws Exception {
        for (long id : List.of(20L, 21L, 22L)) {
            when(menu.item(id)).thenReturn(new MenuItem(id, 1, "团餐", 10_000_000, true, List.of()));
            ok(put("/api/orders/cart").content(json.writeValueAsString(
                    java.util.Map.of("itemId", id, "quantity", 99))), student);
        }
        mvc.perform(auth(post("/api/orders/checkout").content(json.writeValueAsString(
                java.util.Map.of("addressId", 1, "requestId", "large-cart",
                        "expectedPackagingFeeCents", 100, "expectedDeliveryFeeCents", 250))), student))
                .andExpect(status().isBadRequest());
        assertThat(store.cart(student.id())).hasSize(3);
        assertThat(store.byRequest(student.id(), "large-cart")).isEmpty();
        verify(menu, never()).reserve(anyString(), any());
    }

    @Test
    void freeItemNeedsAPositivePayableTotal() throws Exception {
        when(menu.item(3)).thenReturn(new MenuItem(3, 1, "赠饮", 0, true, List.of()));
        basket();
        var cart = store.cart(student.id());
        var address = new Address(1, "同学", "12345678901", "宿舍", 31.23, 121.47);
        var request = new Checkout(1, "free", "", 0, null, 0L, 0L);
        assertThatThrownBy(() -> store.create(student.id(), request, address, cart, new Fees(0, 0)))
                .isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
        assertThat(store.cart(student.id())).isEqualTo(cart);
        assertThat(store.byRequest(student.id(), "free")).isEmpty();
        verify(menu, never()).reserve(anyString(), any());
        assertThat(checkout("with-fees").get("totalCents").asLong()).isEqualTo(350);
    }

    @Test
    void deliveryQuoteIncludesFeesAndPreservesPreferenceOnRetry() throws Exception {
        basket();
        var fees = ok(get("/api/orders/fees"), student);
        assertThat(fees.get("packagingFeeCents").asLong()).isEqualTo(100);
        assertThat(fees.get("deliveryFeeCents").asLong()).isEqualTo(250);
        String slot = java.time.Instant.now().plusSeconds(3600).truncatedTo(java.time.temporal.ChronoUnit.SECONDS)
                .toString();
        var body = new java.util.HashMap<String, Object>();
        body.put("addressId", 1);
        body.put("requestId", "slot");
        body.put("utensils", 2);
        body.put("deliveryAt", slot);
        mvc.perform(auth(post("/api/orders/checkout").content(json.writeValueAsString(body)), student))
                .andExpect(status().isConflict());
        body.put("expectedPackagingFeeCents", 100);
        body.put("expectedDeliveryFeeCents", 250);
        var order = ok(post("/api/orders/checkout").content(json.writeValueAsString(body)), student);
        assertThat(order.get("deliveryAt").asText()).isEqualTo(slot);
        assertThat(order.get("utensils").asInt()).isEqualTo(2);
        assertThat(order.get("merchandiseCents").asLong()).isEqualTo(3180);
        assertThat(order.get("totalCents").asLong()).isEqualTo(3530);
        verify(menu).reserve(anyString(), argThat(r -> r.expectedTotalCents() == 3180));
        body.put("utensils", 3);
        mvc.perform(auth(post("/api/orders/checkout").content(json.writeValueAsString(body)), student))
                .andExpect(status().isConflict());
    }
}
