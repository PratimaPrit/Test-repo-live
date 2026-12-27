package com.tomato.fulfillment.domain;

import static org.junit.jupiter.api.Assertions.*;

import com.tomato.PostgresTest;
import com.tomato.common.*;
import com.tomato.common.id.*;
import com.tomato.common.security.*;
import com.tomato.fulfillment.*;
import com.tomato.location.*;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.IntConsumer;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Import({TestOrders.class, DispatchService.class})
class DispatchRaceIT extends PostgresTest {
    @Autowired
    OrdersApi api;

    @Autowired
    OrderPlacementService placementService;

    @Autowired
    OrderService orderService;

    @Autowired
    OrderQueryService queryService;

    @Autowired
    DispatchService dispatch;

    @Autowired
    FakeLocations location;

    @Autowired
    FakeTraffic traffic;

    @Autowired
    OrderRepository orders;

    @Autowired
    OfferRepository offers;

    @Autowired
    RiderRepository riders;

    @Autowired
    AssignmentRepository assignments;

    @Autowired
    EntityManager entities;

    @Autowired
    PlatformTransactionManager transactions;

    UUID restaurant, customer, rider;

    @BeforeEach
    void fixture() {
        location.online = true;
        location.lat = location.lng = 0;
        traffic.driving = OptionalLong.empty();
        traffic.asked = null;
        restaurant = UUID.randomUUID();
        customer = UUID.randomUUID();
        rider = newRider();
        api.addRestaurant(restaurant, 0, 0, true);
    }

    UUID newRider() {
        return newRider(2);
    }

    UUID newRider(int capacity) {
        UUID id = UUID.randomUUID();
        api.addRider(id, capacity, true);
        return id;
    }

    Actor customer() {
        return new Actor(customer, Role.CUSTOMER, true, null);
    }

    Actor restaurant() {
        return new Actor(restaurant, Role.RESTAURANT, true, null);
    }

    Actor admin() {
        return new Actor(UUID.randomUUID(), Role.ADMIN, false, null);
    }

    Actor rider(UUID id) {
        return new Actor(id, Role.RIDER, true, null);
    }

    CreateOrder body() {
        return body(125, null);
    }

    CreateOrder body(Integer total, List<CartItem> items) {
        return new CreateOrder(
                RestaurantId.of(restaurant),
                items,
                total == null ? null : BigDecimal.valueOf(total),
                new Point(0d, .001d),
                null,
                null);
    }

    UUID placed() {
        return placementService
                .place(customer(), UUID.randomUUID() + "", body())
                .order()
                .id()
                .uuid();
    }

    void paid(UUID id) {
        api.paid(id);
    }

    UUID ready() {
        UUID id = placed();
        paid(id);
        orderService.changeStatus(id, OrderStatus.ACCEPTED, "test", restaurant());
        orderService.changeStatus(id, OrderStatus.READY, "test", restaurant());
        return id;
    }

    NearbyRider candidate(UUID id, double distance) {
        return new NearbyRider(RiderPosition.seen(RiderId.of(id), 0, 0, Instant.now()), distance);
    }

    boolean dispatchTo(UUID id, List<NearbyRider> candidates) {
        return dispatch.offer(id, candidates, 8);
    }

    UUID offer(UUID id) {
        return pendingOffer(id).id;
    }

    UUID offeredRider(UUID id) {
        return pendingOffer(id).riderId;
    }

    Offer pendingOffer(UUID order) {
        var open = offers.findAll().stream()
                .filter(offer -> offer.orderId.equals(order) && offer.status == OfferStatus.PENDING)
                .toList();
        assertEquals(1, open.size());
        return open.getFirst();
    }

    static Order stored(UUID id, OrderRepository orders) {
        return orders.findById(id).orElseThrow();
    }

    Rider stored(UUID rider) {
        return riders.findById(rider).orElseThrow();
    }

    int slotsUsed(UUID rider) {
        var r = stored(rider);
        return r.reserved + r.assigned;
    }

    long activeAssignments(UUID order) {
        return assignments.countByOrderIdAndStatus(order, AssignmentStatus.ACTIVE);
    }
    /** Moves the end of an offer. */
    void letOfferLapse(UUID offer) {
        moveTime(Offer.class, offer, "expiresAt", -1);
    }
    /** Sets a time of the order to so many minutes from now. */
    void at(UUID order, String field, int minutes) {
        moveTime(Order.class, order, field, minutes * 60);
    }

    <E> void moveTime(Class<E> type, UUID id, String field, int seconds) {
        new TransactionTemplate(transactions).executeWithoutResult(s -> {
            var builder = entities.getCriteriaBuilder();
            var change = builder.createCriteriaUpdate(type);
            var row = change.from(type);
            entities.createQuery(
                            change.set(row.<Instant>get(field), Instant.now().plusSeconds(seconds))
                                    .where(builder.equal(row.get("id"), id)))
                    .executeUpdate();
        });
    }

    UUID assigned() {
        UUID id = ready();
        dispatchTo(id, List.of(candidate(rider, 0)));
        dispatch.accept(rider, offer(id), rider(rider));
        return id;
    }

    void deliver(UUID id) {
        orderService.changeStatus(id, OrderStatus.PICKED_UP, "test", rider(rider));
        orderService.changeStatus(id, OrderStatus.DELIVERED, "test", rider(rider));
    }

    static void parallel(int count, IntConsumer work) throws Exception {
        var pool = Executors.newFixedThreadPool(count);
        var gate = new CountDownLatch(1);
        var tasks = new ArrayList<Future<?>>();
        try {
            for (int i = 0; i < count; i++) {
                int n = i;
                tasks.add(pool.submit(() -> {
                    try {
                        gate.await();
                        work.accept(n);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        throw new RuntimeException(e);
                    }
                }));
            }
            gate.countDown();
            for (var task : tasks) task.get(60, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void concurrentProductionDispatchAndAcceptanceHaveOneAssignment() throws Exception {
        UUID id = ready(), other = newRider();
        var candidates = List.of(candidate(rider, 0), candidate(other, 1));
        parallel(24, i -> dispatchTo(id, candidates));
        UUID pending = offer(id), chosen = offeredRider(id);
        parallel(24, i -> dispatch.accept(chosen, pending, rider(chosen)));
        assertEquals(1, activeAssignments(id));
        assertEquals(1, stored(chosen).assigned);
    }

    @Test
    void concurrentOrdersNeverExceedRiderCapacity() throws Exception {
        var ids = new ArrayList<UUID>();
        for (int i = 0; i < 16; i++) ids.add(ready());
        parallel(ids.size(), i -> dispatchTo(ids.get(i), List.of(candidate(rider, 0))));
        var pending = offers.pendingWith(rider);
        assertEquals(2, pending.size());
        parallel(2, i -> dispatch.accept(rider, pending.get(i), rider(rider)));
        assertEquals(2, slotsUsed(rider));
        assertEquals(2, assignments.countByRiderIdAndStatus(rider, AssignmentStatus.ACTIVE));
    }

    @Test
    void riderCapacityAboveTwoIsUsedAndNeverExceeded() throws Exception {
        UUID big = newRider(3);
        var ids = new ArrayList<UUID>();
        for (int i = 0; i < 8; i++) ids.add(ready());
        parallel(ids.size(), i -> dispatchTo(ids.get(i), List.of(candidate(big, 0))));
        var pending = offers.pendingWith(big);
        assertEquals(3, pending.size());
        parallel(3, i -> dispatch.accept(big, pending.get(i), rider(big)));
        assertEquals(3, stored(big).assigned);
        var route = orders.carriedBy(big);
        assertEquals(List.of(0, 1, 2), route.stream().map(o -> o.routePosition).toList());
        for (var o : route) orderService.changeStatus(o.id, OrderStatus.PICKED_UP, "test", rider(big));
        for (var o : route) orderService.changeStatus(o.id, OrderStatus.DELIVERED, "test", rider(big));
        assertEquals(0, slotsUsed(big));
    }

    @Test
    void expiredOfferIsRejectedAndNextRiderGetsOffer() {
        UUID id = ready(), next = newRider();
        var candidates = List.of(candidate(rider, 0), candidate(next, 1));
        dispatchTo(id, candidates);
        UUID old = offer(id);
        letOfferLapse(old);
        assertEquals(
                "OFFER_EXPIRED",
                assertThrows(ApiException.class, () -> dispatch.accept(rider, old, rider(rider))).code);
        dispatch.expire(old);
        dispatchTo(id, candidates);
        assertEquals(next, offeredRider(id));
        assertEquals(0, stored(rider).reserved);
    }

    @Test
    void creationIsIdempotentUnderConcurrency() throws Exception {
        String key = UUID.randomUUID() + "";
        var ids = ConcurrentHashMap.<OrderId>newKeySet();
        parallel(
                16,
                i -> ids.add(
                        placementService.place(customer(), key, body()).order().id()));
        assertEquals(1, ids.size());
        var changed = body(126, null);
        assertEquals(
                "IDEMPOTENCY_CONFLICT",
                assertThrows(ApiException.class, () -> placementService.place(customer(), key, changed)).code);
    }

    @Test
    void paymentGateCancellationCutoffAndDeliveryReleaseCapacity() {
        UUID id = placed();
        assertEquals(
                "PAYMENT_NOT_CONFIRMED",
                assertThrows(
                                ApiException.class,
                                () -> orderService.changeStatus(id, OrderStatus.ACCEPTED, "test", restaurant()))
                        .code);
        assertThrows(ApiException.class, () -> orderService.changeStatus(id, OrderStatus.READY, "test", restaurant()));
        paid(id);
        orderService.changeStatus(id, OrderStatus.ACCEPTED, "test", restaurant());
        orderService.changeStatus(id, OrderStatus.READY, "test", restaurant());
        assertThrows(
                ApiException.class, () -> orderService.changeStatus(id, OrderStatus.CANCELLED, "test", customer()));
        dispatchTo(id, List.of(candidate(rider, 0)));
        dispatch.accept(rider, offer(id), rider(rider));
        assertThrows(
                ApiException.class, () -> orderService.changeStatus(id, OrderStatus.DELIVERED, "test", rider(rider)));
        orderService.changeStatus(id, OrderStatus.PICKED_UP, "test", rider(rider));
        orderService.changeStatus(id, OrderStatus.DELIVERED, "test", rider(rider));
        assertEquals(0, slotsUsed(rider));
        assertFalse(stored(rider).routeStarted);
    }

    @Test
    void cancellationBeforeReadyAndDuplicatePaymentRemainConsistent() {
        UUID id = placed();
        orderService.changeStatus(id, OrderStatus.CANCELLED, "test", customer());
        paid(id);
        paid(id);
        assertEquals(OrderStatus.CANCELLED, stored(id, orders).status);
        assertEquals(RefundStatus.PENDING, stored(id, orders).refundStatus);
        assertThrows(
                ApiException.class, () -> orderService.changeStatus(id, OrderStatus.ACCEPTED, "test", restaurant()));
    }

    @Test
    void readyAndCancelledAtTheSameMomentLetsOnlyOneWin() throws Exception {
        for (int round = 0; round < 10; round++) {
            UUID id = placed();
            paid(id);
            orderService.changeStatus(id, OrderStatus.ACCEPTED, "test", restaurant());
            var won = new ConcurrentLinkedQueue<OrderStatus>();
            parallel(8, i -> {
                var next = i % 2 == 0 ? OrderStatus.READY : OrderStatus.CANCELLED;
                try {
                    orderService.changeStatus(id, next, "test", i % 2 == 0 ? restaurant() : customer());
                    won.add(next);
                } catch (ApiException e) {
                    assertEquals(409, e.status);
                }
            });
            assertEquals(1, won.size());
            assertEquals(won.peek(), stored(id, orders).status);
        }
    }

    @Test
    void paymentsAndTripsOfOneRestaurantDoNotBlockEachOther() throws Exception {
        var carried = new ArrayList<UUID>();
        for (int i = 0; i < 3; i++) carried.add(ready());
        UUID big = newRider(3);
        parallel(12, i -> {
            UUID id = carried.get(i % 3);
            if (i < 6) paid(id);
            else dispatchTo(id, List.of(candidate(big, 0)));
        });
        for (var id : carried) dispatch.accept(big, offer(id), rider(big));
        assertEquals(3, stored(big).assigned);
    }

    @Test
    void offlineRiderCannotAccept() {
        UUID id = ready();
        dispatchTo(id, List.of(candidate(rider, 0)));
        UUID pending = offer(id);
        location.online = false;
        assertEquals(
                "RIDER_OFFLINE",
                assertThrows(ApiException.class, () -> dispatch.accept(rider, pending, rider(rider))).code);
    }

    @Test
    void occupiedRidersAreNotReportedAsAvailable() {
        UUID a = ready(), b = ready();
        dispatchTo(a, List.of(candidate(rider, 0)));
        dispatch.accept(rider, offer(a), rider(rider));
        dispatchTo(b, List.of(candidate(rider, 0)));
        dispatch.accept(rider, offer(b), rider(rider));
        UUID third = ready();
        assertFalse(dispatchTo(third, List.of(candidate(rider, 0))));
        assertEquals(0, stored(third, orders).latestSearchCount);
    }

    @Test
    void theNearestRiderWithRoomIsAskedUnlessOrdersOutnumberRiders() {
        restaurant = UUID.randomUUID();
        api.addRestaurant(restaurant, 10, 10, true);
        assigned();
        UUID free = newRider(), alreadyOffered = ready(), second = ready();
        dispatchTo(alreadyOffered, List.of(candidate(newRider(), 0)));
        ready();
        var nearestIsLoaded = List.of(candidate(rider, 0), candidate(free, .5));

        dispatchTo(second, nearestIsLoaded);
        assertEquals(rider, offeredRider(second));

        dispatch.reject(rider, offer(second), rider(rider));
        letCooldownPass(second);
        ready();
        dispatchTo(second, nearestIsLoaded);
        assertEquals(free, offeredRider(second));
    }

    /** Ends the wait after a declined offer. */
    void letCooldownPass(UUID order) {
        for (var offer : offers.findAll())
            if (offer.orderId.equals(order)) moveTime(Offer.class, offer.id, "finishedAt", -61);
    }

    @Test
    void etaOfAnOrderOnBoardIgnoresOneStillAtTheRestaurant() {
        UUID first = assigned(), second = assigned();
        orderService.changeStatus(first, OrderStatus.PICKED_UP, "test", rider(rider));
        location.lat = .02;
        long far = eta(first);
        location.lat = .002;
        long near = eta(first);
        assertTrue(near < far, near + " should be less than " + far);
        assertEquals(Geo.seconds(.002, 0, 0, .001) + 120, near);
        assertTrue(eta(second) > near, "The second order still has to be fetched.");
    }

    @Test
    void testOrdersMayNameTheirOwnItems() {
        assertEquals("250.00", totalOf(null, item("Dosa", 100, 2), item("Dosa", 50, null)));
        assertEquals("250.00", totalOf(250, item("Dosa", 250, null)));
        assertEquals("90.00", totalOf(90, item("Dosa", null, 3)));
        assertEquals("TOTAL_MISMATCH", refusalOf(1, item("Dosa", 250, null)));
        assertEquals("INVALID_AMOUNT", refusalOf(null, item("Dosa", null, null)));
        assertEquals("INVALID_INPUT", refusalOf(null, item(null, 100, null)));
        assertEquals("INVALID_INPUT", refusalOf(null, item("Dosa", 100, 21)));
    }

    CartItem item(String name, Integer price, Integer quantity) {
        return new CartItem(null, name, price == null ? null : BigDecimal.valueOf(price), quantity);
    }

    String totalOf(Integer total, CartItem... items) {
        return placementService
                .place(customer(), UUID.randomUUID() + "", body(total, List.of(items)))
                .order()
                .total()
                .toString();
    }

    String refusalOf(Integer total, CartItem... items) {
        return assertThrows(ApiException.class, () -> totalOf(total, items)).code;
    }

    @Test
    void theSameAmountWrittenDifferentlyIsTheSameRequest() {
        var customer = customer();
        var first = placementService.place(customer, "k", body());
        var cents = new CreateOrder(
                RestaurantId.of(restaurant), null, new BigDecimal("125.00"), new Point(0d, .001d), null, null);
        var second = placementService.place(customer, "k", cents);
        assertTrue(second.replay());
        assertEquals(first.order(), second.order());
    }

    @Test
    void theNewestOrderOfACustomerIsFound() {
        assertTrue(api.latestOf(customer).isEmpty());
        placed();
        UUID newest = placed();
        assertEquals(newest, api.latestOf(customer).get());
    }

    @Test
    void everyoneListsOnlyTheirOwnOrdersNewestFirst() {
        UUID first = assigned(), second = placed();
        assertEquals(List.of(second, first), listed(customer()));
        assertEquals(List.of(second, first), listed(restaurant()));
        assertEquals(List.of(first), listed(rider(rider)));
        assertEquals(List.of(), listed(rider(UUID.randomUUID())));
        assertEquals(403, assertThrows(ApiException.class, () -> listed(admin())).status);
    }

    List<UUID> listed(Actor actor) {
        return queryService.ordersOf(actor).stream()
                .map(order -> order.id().uuid())
                .toList();
    }

    @Test
    void aStatusIsReachedOnlyOnce() {
        UUID id = assigned();
        orderService.changeStatus(id, OrderStatus.PICKED_UP, "test", rider(rider));
        assertRefused(id, OrderStatus.PICKED_UP, rider(rider));
        orderService.changeStatus(id, OrderStatus.DELIVERED, "test", rider(rider));
        assertRefused(id, OrderStatus.DELIVERED, rider(rider));
        UUID cancelled = placed();
        orderService.changeStatus(cancelled, OrderStatus.CANCELLED, "test", customer());
        assertRefused(cancelled, OrderStatus.CANCELLED, customer());
    }

    void assertRefused(UUID id, OrderStatus status, Actor actor) {
        var refused = assertThrows(ApiException.class, () -> orderService.changeStatus(id, status, "test", actor));
        assertEquals(409, refused.status);
        assertEquals("ILLEGAL_TRANSITION", refused.code);
    }

    @Test
    void thereIsAnEtaFromOrderingToDelivery() {
        long trip = Geo.seconds(0, 0, 0, .001) + 120;
        UUID id = placed();
        assertEquals(1260 + trip, eta(id));
        paid(id);
        orderService.changeStatus(id, OrderStatus.ACCEPTED, "test", restaurant());
        assertEquals(1140 + trip, eta(id), 5);
        orderService.changeStatus(id, OrderStatus.READY, "test", restaurant());
        assertEquals(240 + trip, eta(id));
        UUID cancelled = placed();
        orderService.changeStatus(cancelled, OrderStatus.CANCELLED, "test", admin());
        assertNull(queryService.tracking(cancelled).order().eta_seconds());
    }

    @Test
    void aSilentRiderKeepsTheEtaOfTheLastKnownPosition() {
        UUID id = assigned();
        location.lat = .02;
        long online = eta(id);
        location.online = false;
        assertEquals(online, eta(id));
    }

    @Test
    void trafficCountsBeforeThereIsARider() {
        UUID id = placed();
        traffic.driving = OptionalLong.of(600);
        var read = queryService.tracking(id, customer()).order();
        assertEquals(1260 + 600 + 120L, read.eta_seconds());
        assertEquals(EtaMethod.LIVE_TRAFFIC, read.eta_method());
        assertEquals(List.of(new Geo.Point(0, 0), new Geo.Point(0, .001)), traffic.asked);
    }

    @Test
    void aStrangerCannotSpendTrafficCalls() {
        UUID id = placed();
        traffic.driving = OptionalLong.of(600);
        var stranger = new Actor(UUID.randomUUID(), Role.CUSTOMER, true, null);
        assertThrows(ApiException.class, () -> queryService.tracking(id, stranger));
        assertNull(traffic.asked);
    }

    @Test
    void theEtaCoversTheWholeRouteOfTheRider() {
        UUID id = assigned();
        traffic.driving = OptionalLong.of(1000);
        var live = queryService.tracking(id).order();
        assertEquals(1240L, live.eta_seconds(), "The drive and two stops.");
        assertEquals(EtaMethod.LIVE_TRAFFIC, live.eta_method());
        assertEquals(3, traffic.asked.size(), "The rider, the restaurant and the customer.");
        traffic.driving = OptionalLong.empty();
        assertEquals(
                EtaMethod.DISTANCE_ESTIMATE, queryService.tracking(id).order().eta_method());
    }

    long eta(UUID id) {
        return queryService.tracking(id).order().eta_seconds();
    }

    @Test
    void aLateDeliveryKeepsTheStageThatCausedIt() {
        UUID id = placed();
        paid(id);
        orderService.changeStatus(id, OrderStatus.ACCEPTED, "test", restaurant());
        at(id, "createdAt", -50);
        at(id, "paidAt", -49);
        at(id, "acceptedAt", -48);
        at(id, "promisedDeliveryAt", -10);
        assertEquals(
                List.of(DelayReason.PREPARATION_DELAY, DelayReason.DELIVERY_DELAY),
                queryService.delays(id).delay_reasons());
        orderService.changeStatus(id, OrderStatus.READY, "test", restaurant());
        dispatchTo(id, List.of(candidate(rider, 0)));
        dispatch.accept(rider, offer(id), rider(rider));
        deliver(id);
        var delays = queryService.delays(id);
        assertEquals(true, delays.is_late());
        assertEquals(List.of(DelayReason.PREPARATION_DELAY, DelayReason.DELIVERY_DELAY), delays.delay_reasons());
    }

    @Test
    void aPunctualDeliveryIsNotLateWhenAskedAboutLater() {
        UUID id = assigned();
        deliver(id);
        at(id, "deliveredAt", -30);
        at(id, "promisedDeliveryAt", -20);
        var delays = queryService.delays(id);
        assertEquals(false, delays.target_passed());
        assertEquals(List.of(DelayReason.NOT_DELAYED), delays.delay_reasons());
    }

    @Test
    void operationsSeeStuckOrdersAndNoPunctualOnes() {
        UUID unpaid = placed(), unanswered = placed(), cooking = placed(), punctual = assigned();
        at(unpaid, "createdAt", -6);
        paid(unanswered);
        at(unanswered, "paidAt", -3);
        paid(cooking);
        orderService.changeStatus(cooking, OrderStatus.ACCEPTED, "test", restaurant());
        at(cooking, "acceptedAt", -25);
        at(punctual, "readyAt", -4);
        at(punctual, "promisedDeliveryAt", 20);
        var listed = new HashMap<UUID, List<DelayReason>>();
        for (var d : queryService.delayed(admin())) listed.put(d.order_id().uuid(), d.delay_reasons());
        assertEquals(List.of(DelayReason.PAYMENT_PENDING), listed.get(unpaid));
        assertEquals(List.of(DelayReason.RESTAURANT_ACCEPTANCE_PENDING), listed.get(unanswered));
        assertEquals(List.of(DelayReason.PREPARATION_DELAY), listed.get(cooking));
        assertFalse(listed.containsKey(punctual));
        location.online = false;
        assertTrue(queryService.delayed(admin()).stream()
                .anyMatch(d -> punctual.equals(d.order_id().uuid())
                        && List.of(DelayReason.RIDER_LOCATION_STALE).equals(d.delay_reasons())));
    }
}
