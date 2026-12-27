package com.tomato.payment.domain;

import static org.junit.jupiter.api.Assertions.*;

import com.tomato.PostgresTest;
import com.tomato.common.*;
import com.tomato.fulfillment.OrdersApi;
import com.tomato.fulfillment.domain.TestOrders;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;

@Import({TestOrders.class, PaymentService.class, RefundService.class})
class WebhookIT extends PostgresTest {
    static final String SECRET = "evaluation-secret-for-integration-tests";

    @Autowired
    PaymentService service;

    @Autowired
    RefundService refundService;

    @Autowired
    OrdersApi orders;

    @Autowired
    TestOrders testOrders;

    @Autowired
    PaymentRepository payments;

    @Autowired
    RefundRepository refunds;

    MockProvider provider;
    UUID order;

    @BeforeEach
    void fixture() {
        order = testOrders.placed(true);
        provider = new MockProvider(service, true, SECRET);
    }

    byte[] event(String eventId) {
        return event(eventId, 125);
    }

    byte[] event(String eventId, int amount) {
        return Json.write(Json.map(
                        "id",
                        eventId,
                        "type",
                        "payment.succeeded",
                        "data",
                        Json.map("order_id", order, "amount", amount)))
                .getBytes(StandardCharsets.UTF_8);
    }

    String signature(byte[] body) {
        String timestamp = Long.toString(System.currentTimeMillis() / 1000);
        byte[] prefix = (timestamp + ".").getBytes(StandardCharsets.UTF_8),
                message = Arrays.copyOf(prefix, prefix.length + body.length);
        System.arraycopy(body, 0, message, prefix.length, body.length);
        return "t=" + timestamp + ",v1=" + HexFormat.of().formatHex(Signatures.hmac(SECRET, message));
    }

    void pay() {
        byte[] body = event(UUID.randomUUID().toString());
        provider.receive(body, signature(body));
    }

    boolean recorded() {
        return payments.existsById(order);
    }

    Object field(String name) {
        return orders.view(order.toString()).get(name);
    }

    @Test
    void simultaneousReplayPaysOnce() throws Exception {
        long before = (long) field("version");
        byte[] body = event(UUID.randomUUID().toString());
        String sig = signature(body);
        var pool = Executors.newFixedThreadPool(16);
        var gate = new CountDownLatch(1);
        var jobs = new ArrayList<Future<?>>();
        var accepted = new AtomicInteger();
        try {
            for (int i = 0; i < 16; i++)
                jobs.add(pool.submit(() -> {
                    try {
                        gate.await();
                        provider.receive(body, sig);
                        accepted.incrementAndGet();
                    } catch (ApiException e) {
                        assertEquals("WEBHOOK_REPLAY", e.code);
                    } catch (InterruptedException e) {
                        throw new RuntimeException(e);
                    }
                }));
            gate.countDown();
            for (var job : jobs) job.get(30, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }
        assertEquals(1, accepted.get());
        assertTrue(recorded());
        assertEquals("SUCCEEDED", field("payment_status"));
        assertEquals(before + 1, field("version"));
        pay();
        assertEquals(before + 1, field("version"));
    }

    @Test
    void aRefusedAmountLeavesNothingBehind() {
        String id = UUID.randomUUID().toString();
        byte[] wrong = event(id, 126), right = event(id);
        assertEquals(
                "AMOUNT_MISMATCH",
                assertThrows(ApiException.class, () -> provider.receive(wrong, signature(wrong))).code);
        assertFalse(recorded());
        assertEquals("PENDING", field("payment_status"));
        provider.receive(right, signature(right));
        assertEquals("SUCCEEDED", field("payment_status"));
    }

    @Test
    void invalidSignatureDoesNotWritePayment() {
        byte[] body = event("invalid");
        assertEquals(401, assertThrows(ApiException.class, () -> provider.receive(body, "invalid")).status);
        assertFalse(recorded());
    }

    @Test
    void theMockProviderIsOffWithoutTestHooks() {
        byte[] body = event("off");
        assertEquals(
                404,
                assertThrows(
                                ApiException.class,
                                () -> new MockProvider(service, false, SECRET).receive(body, signature(body)))
                        .status);
        assertFalse(recorded());
    }

    @Test
    void anOrderOfARealCustomerIsPaidAndRefundedThroughTheMock() {
        order = testOrders.placed(false);
        pay();
        assertEquals("SUCCEEDED", field("payment_status"));
        testOrders.cancel(order);
        assertEquals("PENDING", field("refund_status"));
        refundService.payPending();
        assertEquals("SUCCEEDED", field("refund_status"));
    }

    @Test
    void cancellationBeforePaymentCreatesOnlyOneRefund() {
        testOrders.cancel(order);
        assertEquals("NOT_REQUIRED", field("refund_status"));
        assertFalse(refunds.existsById(order));
        pay();
        pay();
        assertEquals("CANCELLED", field("status"));
        assertTrue(refunds.existsById(order));
        refundService.payPending();
        assertEquals(RefundStatus.SUCCEEDED, refunds.findById(order).orElseThrow().status);
        assertEquals("SUCCEEDED", field("refund_status"));
    }

    @Test
    void severalWorkersPayARefundOnce() throws Exception {
        pay();
        testOrders.cancel(order);
        long before = (long) field("version");
        var pool = Executors.newFixedThreadPool(8);
        var gate = new CountDownLatch(1);
        var workers = new ArrayList<Future<?>>();
        try {
            for (int i = 0; i < 8; i++)
                workers.add(pool.submit(() -> {
                    gate.await();
                    refundService.payPending();
                    return null;
                }));
            gate.countDown();
            for (var worker : workers) worker.get(30, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }
        assertEquals("SUCCEEDED", field("refund_status"));
        assertEquals(before + 1, field("version"));
    }
}
