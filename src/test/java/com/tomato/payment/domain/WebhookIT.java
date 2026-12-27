package com.tomato.payment.domain;

import static org.junit.jupiter.api.Assertions.*;

import com.tomato.PostgresTest;
import com.tomato.common.*;
import com.tomato.common.id.OrderId;
import com.tomato.fulfillment.*;
import com.tomato.fulfillment.domain.TestOrders;
import java.math.BigDecimal;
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
        return Json.write(new PaymentEvent(
                        eventId,
                        "payment.succeeded",
                        new PaymentEvent.Data(OrderId.of(order), BigDecimal.valueOf(amount))))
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

    OrderView stored() {
        return orders.view(order);
    }

    String paymentStatus() {
        return stored().payment_status().name();
    }

    String refundStatus() {
        return stored().refund_status().name();
    }

    @Test
    void simultaneousReplayPaysOnce() throws Exception {
        long before = stored().version();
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
        assertEquals("SUCCEEDED", paymentStatus());
        assertEquals(before + 1, stored().version());
        pay();
        assertEquals(before + 1, stored().version());
    }

    @Test
    void aRefusedAmountLeavesNothingBehind() {
        String id = UUID.randomUUID().toString();
        byte[] wrong = event(id, 126), right = event(id);
        assertEquals(
                "AMOUNT_MISMATCH",
                assertThrows(ApiException.class, () -> provider.receive(wrong, signature(wrong))).code);
        assertFalse(recorded());
        assertEquals("PENDING", paymentStatus());
        provider.receive(right, signature(right));
        assertEquals("SUCCEEDED", paymentStatus());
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
        assertEquals("SUCCEEDED", paymentStatus());
        testOrders.cancel(order);
        assertEquals("PENDING", refundStatus());
        refundService.payPending();
        assertEquals("SUCCEEDED", refundStatus());
    }

    @Test
    void cancellationBeforePaymentCreatesOnlyOneRefund() {
        testOrders.cancel(order);
        assertEquals("NOT_REQUIRED", refundStatus());
        assertFalse(refunds.existsById(order));
        pay();
        pay();
        assertEquals(OrderStatus.CANCELLED, stored().status());
        assertTrue(refunds.existsById(order));
        refundService.payPending();
        assertEquals(
                com.tomato.payment.domain.RefundStatus.SUCCEEDED,
                refunds.findById(order).orElseThrow().status);
        assertEquals("SUCCEEDED", refundStatus());
    }

    @Test
    void aRefundThatFailsDoesNotHoldUpTheNextOne() {
        var unknownOrder = payments.save(new Payment(UUID.randomUUID(), "evt-" + UUID.randomUUID(), 12500));
        var failing = refunds.save(new Refund(unknownOrder));
        pay();
        testOrders.cancel(order);
        assertEquals(List.of(failing.orderId, order), refunds.pendingOrders());
        refundService.payPending();
        assertEquals("SUCCEEDED", refundStatus());
        assertEquals(List.of(failing.orderId), refunds.pendingOrders());
        refunds.delete(failing);
    }

    @Test
    void severalWorkersPayARefundOnce() throws Exception {
        pay();
        testOrders.cancel(order);
        long before = stored().version();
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
        assertEquals("SUCCEEDED", refundStatus());
        assertEquals(before + 1, stored().version());
    }
}
