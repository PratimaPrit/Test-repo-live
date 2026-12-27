package com.tomato.fulfillment.domain;

import static org.junit.jupiter.api.Assertions.*;

import com.tomato.PostgresTest;
import com.tomato.common.*;
import com.tomato.common.security.Actor;
import com.tomato.fulfillment.OrdersApi;
import com.tomato.location.FakeLocations;
import jakarta.persistence.EntityManager;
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

    String restaurant, customer, rider;

    @BeforeEach
    void fixture() {
        location.online = true;
        location.lat = location.lng = 0;
        traffic.driving = OptionalLong.empty();
        traffic.asked = null;
        restaurant = UUID.randomUUID().toString();
        customer = UUID.randomUUID().toString();
        rider = newRider();
        api.addRestaurant(UUID.fromString(restaurant), 0, 0, true);
    }

    String newRider() {
        return newRider(2);
    }

    String newRider(int capacity) {
        UUID id = UUID.randomUUID();
        api.addRider(id, capacity, true);
        return id.toString();
    }

    Actor customer() {
        return new Actor(customer, "customer", true, null);
    }

    Actor restaurant() {
        return new Actor(restaurant, "restaurant", true, null);
    }

    Actor admin() {
        return new Actor(UUID.randomUUID().toString(), "admin", false, null);
    }

    Actor rider(String id) {
        return new Actor(id, "rider", true, null);
    }

    Map<String, Object> body() {
        return Json.map(
                "restaurant_id", restaurant, "total", 125, "delivery_location", Json.map("lat", 0d, "lng", .001d));
    }

    String placed() {
        return Json.str(placementService
                .place(customer(), UUID.randomUUID().toString(), body())
                .order()
                .get("id"));
    }

    void paid(String id) {
        api.paid(UUID.fromString(id));
    }

    String ready() {
        String id = placed();
        paid(id);
        orderService.changeStatus(id, "ACCEPTED", "test", restaurant());
        orderService.changeStatus(id, "READY", "test", restaurant());
        return id;
    }

    Map<String, Object> candidate(String id, double distance) {
        return Json.map(
                "rider_id",
                id,
                "distance_km",
                distance,
                "lat",
                0d,
                "lng",
                0d,
                "online",
                true,
                "observed_at",
                Instant.now().toString());
    }

    boolean dispatchTo(String id, List<Map<String, Object>> candidates) {
        return dispatch.offer(UUID.fromString(id), candidates, 8);
    }

    String offer(String id) {
        var open = offers.pendingFor(UUID.fromString(id));
        assertEquals(1, open.size());
        return open.getFirst().toString();
    }

    String offeredRider(String id) {
        return offers.findById(UUID.fromString(offer(id))).orElseThrow().riderId.toString();
    }

    static Order stored(String id, OrderRepository orders) {
        return orders.findById(UUID.fromString(id)).orElseThrow();
    }

    Rider stored(String rider) {
        return riders.findById(UUID.fromString(rider)).orElseThrow();
    }

    int slotsUsed(String rider) {
        var r = stored(rider);
        return r.reserved + r.assigned;
    }

    long activeAssignments(String order) {
        return assignments.countByOrderIdAndStatus(UUID.fromString(order), AssignmentStatus.ACTIVE);
    }
    /** Moves the end of an offer. */
    void letOfferLapse(String offer) {
        moveTime(Offer.class, offer, "expiresAt", -1);
    }
    /** Sets a time of the order to so many minutes from now. */
    void at(String order, String field, int minutes) {
        moveTime(Order.class, order, field, minutes * 60);
    }

    <E> void moveTime(Class<E> type, String id, String field, int seconds) {
        new TransactionTemplate(transactions).executeWithoutResult(s -> {
            var builder = entities.getCriteriaBuilder();
            var change = builder.createCriteriaUpdate(type);
            var row = change.from(type);
            entities.createQuery(
                            change.set(row.<Instant>get(field), Instant.now().plusSeconds(seconds))
                                    .where(builder.equal(row.get("id"), UUID.fromString(id))))
                    .executeUpdate();
        });
    }

    String assigned() {
        String id = ready();
        dispatchTo(id, List.of(candidate(rider, 0)));
        dispatch.accept(rider, offer(id), rider(rider));
        return id;
    }

    void deliver(String id) {
        orderService.changeStatus(id, "PICKED_UP", "test", rider(rider));
        orderService.changeStatus(id, "DELIVERED", "test", rider(rider));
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
        String id = ready(), other = newRider();
        var candidates = List.of(candidate(rider, 0), candidate(other, 1));
        parallel(24, i -> dispatchTo(id, candidates));
        String pending = offer(id), chosen = offeredRider(id);
        parallel(24, i -> dispatch.accept(chosen, pending, rider(chosen)));
        assertEquals(1, activeAssignments(id));
        assertEquals(1, stored(chosen).assigned);
    }

    @Test
    void concurrentOrdersNeverExceedRiderCapacity() throws Exception {
        var ids = new ArrayList<String>();
        for (int i = 0; i < 16; i++) ids.add(ready());
        parallel(ids.size(), i -> dispatchTo(ids.get(i), List.of(candidate(rider, 0))));
        var pending = offers.pendingWith(UUID.fromString(rider));
        assertEquals(2, pending.size());
        parallel(2, i -> dispatch.accept(rider, pending.get(i).toString(), rider(rider)));
        assertEquals(2, slotsUsed(rider));
        assertEquals(2, assignments.countByRiderIdAndStatus(UUID.fromString(rider), AssignmentStatus.ACTIVE));
    }

    @Test
    void riderCapacityAboveTwoIsUsedAndNeverExceeded() throws Exception {
        String big = newRider(3);
        var ids = new ArrayList<String>();
        for (int i = 0; i < 8; i++) ids.add(ready());
        parallel(ids.size(), i -> dispatchTo(ids.get(i), List.of(candidate(big, 0))));
        var pending = offers.pendingWith(UUID.fromString(big));
        assertEquals(3, pending.size());
        parallel(3, i -> dispatch.accept(big, pending.get(i).toString(), rider(big)));
        assertEquals(3, stored(big).assigned);
        var route = orders.carriedBy(UUID.fromString(big));
        assertEquals(List.of(0, 1, 2), route.stream().map(o -> o.routePosition).toList());
        for (var o : route) orderService.changeStatus(o.id.toString(), "PICKED_UP", "test", rider(big));
        for (var o : route) orderService.changeStatus(o.id.toString(), "DELIVERED", "test", rider(big));
        assertEquals(0, slotsUsed(big));
    }

    @Test
    void reassigningFreesTheRiderAndDispatchesAgain() {
        String id = ready();
        dispatchTo(id, List.of(candidate(rider, 0)));
        dispatch.accept(rider, offer(id), rider(rider));
        orderService.reassign(id, "rider unreachable", admin());
        assertEquals(0, slotsUsed(rider));
        assertNull(stored(id, orders).riderId);
        String next = newRider();
        dispatchTo(id, List.of(candidate(next, 0)));
        dispatch.accept(next, offer(id), rider(next));
        assertEquals(1, activeAssignments(id));
        assertEquals(2, assignments.countByOrderId(UUID.fromString(id)));
    }

    @Test
    void expiredOfferIsRejectedAndNextRiderGetsOffer() {
        String id = ready(), next = newRider();
        var candidates = List.of(candidate(rider, 0), candidate(next, 1));
        dispatchTo(id, candidates);
        String old = offer(id);
        letOfferLapse(old);
        assertEquals(
                "OFFER_EXPIRED",
                assertThrows(ApiException.class, () -> dispatch.accept(rider, old, rider(rider))).code);
        dispatch.expire(UUID.fromString(old));
        dispatchTo(id, candidates);
        assertEquals(next, offeredRider(id));
        assertEquals(0, stored(rider).reserved);
    }

    @Test
    void creationIsIdempotentUnderConcurrency() throws Exception {
        String key = UUID.randomUUID().toString();
        var ids = ConcurrentHashMap.<String>newKeySet();
        parallel(
                16,
                i -> ids.add(Json.str(
                        placementService.place(customer(), key, body()).order().get("id"))));
        assertEquals(1, ids.size());
        var changed = body();
        changed.put("total", 126);
        assertEquals(
                "IDEMPOTENCY_CONFLICT",
                assertThrows(ApiException.class, () -> placementService.place(customer(), key, changed)).code);
    }

    @Test
    void paymentGateCancellationCutoffAndDeliveryReleaseCapacity() {
        String id = placed();
        assertEquals(
                "PAYMENT_NOT_CONFIRMED",
                assertThrows(ApiException.class, () -> orderService.changeStatus(id, "ACCEPTED", "test", restaurant()))
                        .code);
        assertThrows(ApiException.class, () -> orderService.changeStatus(id, "READY", "test", restaurant()));
        paid(id);
        orderService.changeStatus(id, "ACCEPTED", "test", restaurant());
        orderService.changeStatus(id, "READY", "test", restaurant());
        assertThrows(ApiException.class, () -> orderService.changeStatus(id, "CANCELLED", "test", customer()));
        dispatchTo(id, List.of(candidate(rider, 0)));
        dispatch.accept(rider, offer(id), rider(rider));
        assertThrows(ApiException.class, () -> orderService.changeStatus(id, "DELIVERED", "test", rider(rider)));
        orderService.changeStatus(id, "PICKED_UP", "test", rider(rider));
        orderService.changeStatus(id, "DELIVERED", "test", rider(rider));
        assertEquals(0, slotsUsed(rider));
        assertFalse(stored(rider).routeStarted);
    }

    @Test
    void cancellationBeforeReadyAndDuplicatePaymentRemainConsistent() {
        String id = placed();
        orderService.changeStatus(id, "CANCELLED", "test", customer());
        paid(id);
        paid(id);
        assertEquals(OrderStatus.CANCELLED, stored(id, orders).status);
        assertEquals(RefundStatus.PENDING, stored(id, orders).refundStatus);
        assertThrows(ApiException.class, () -> orderService.changeStatus(id, "ACCEPTED", "test", restaurant()));
    }

    @Test
    void offlineRiderCannotAccept() {
        String id = ready();
        dispatchTo(id, List.of(candidate(rider, 0)));
        String pending = offer(id);
        location.online = false;
        assertEquals(
                "RIDER_OFFLINE",
                assertThrows(ApiException.class, () -> dispatch.accept(rider, pending, rider(rider))).code);
    }

    @Test
    void occupiedRidersAreNotReportedAsAvailable() {
        String a = ready(), b = ready();
        dispatchTo(a, List.of(candidate(rider, 0)));
        dispatch.accept(rider, offer(a), rider(rider));
        dispatchTo(b, List.of(candidate(rider, 0)));
        dispatch.accept(rider, offer(b), rider(rider));
        String third = ready();
        assertFalse(dispatchTo(third, List.of(candidate(rider, 0))));
        assertEquals(0, stored(third, orders).latestSearchCount);
    }

    @Test
    void theNearestRiderWithRoomIsAskedUnlessOrdersOutnumberRiders() {
        restaurant = UUID.randomUUID().toString();
        api.addRestaurant(UUID.fromString(restaurant), 10, 10, true);
        assigned();
        String free = newRider(), alreadyOffered = ready(), second = ready();
        dispatchTo(alreadyOffered, List.of(candidate(newRider(), 0)));
        ready();
        var nearestIsLoaded = List.of(candidate(rider, 0), candidate(free, .5));

        dispatchTo(second, nearestIsLoaded);
        assertEquals(rider, offeredRider(second));

        orderService.reassign(second, "try again", admin());
        letCooldownPass(second);
        ready();
        dispatchTo(second, nearestIsLoaded);
        assertEquals(free, offeredRider(second));
    }

    /** Ends the wait after a withdrawn offer. */
    void letCooldownPass(String order) {
        for (var offer : offers.findAll())
            if (offer.orderId.toString().equals(order)) moveTime(Offer.class, offer.id.toString(), "finishedAt", -61);
    }

    @Test
    void etaOfAnOrderOnBoardIgnoresOneStillAtTheRestaurant() {
        String first = assigned(), second = assigned();
        orderService.changeStatus(first, "PICKED_UP", "test", rider(rider));
        location.lat = .02;
        long far = (long) queryService.tracking(first).get("eta_seconds");
        location.lat = .002;
        long near = (long) queryService.tracking(first).get("eta_seconds");
        assertTrue(near < far, near + " should be less than " + far);
        assertEquals(Geo.seconds(.002, 0, 0, .001) + 120, near);
        assertTrue(
                (long) queryService.tracking(second).get("eta_seconds") > near,
                "The second order still has to be fetched.");
    }

    @Test
    void testOrdersMayNameTheirOwnItems() {
        assertEquals("250.00", totalOf(null, Json.map("name", "Dosa", "price", 100, "qty", 2), dosa(50)));
        assertEquals("250.00", totalOf(250, dosa(250)));
        assertEquals("90.00", totalOf(90, Json.map("name", "Dosa", "quantity", 3)));
        assertEquals("TOTAL_MISMATCH", refusalOf(1, dosa(250)));
        assertEquals("INVALID_AMOUNT", refusalOf(null, Json.map("name", "Dosa")));
        assertEquals("INVALID_INPUT", refusalOf(null, Json.map("price", 100)));
    }

    Map<String, Object> dosa(int price) {
        return Json.map("name", "Dosa", "price", price);
    }

    @SafeVarargs
    final String totalOf(Integer total, Map<String, Object>... items) {
        var body = body();
        body.remove("total");
        if (total != null) body.put("total", total);
        body.put("items", List.of(items));
        return placementService
                .place(customer(), UUID.randomUUID().toString(), body)
                .order()
                .get("total")
                .toString();
    }

    @SafeVarargs
    final String refusalOf(Integer total, Map<String, Object>... items) {
        return assertThrows(ApiException.class, () -> totalOf(total, items)).code;
    }

    @Test
    void theNewestOrderOfACustomerIsFound() {
        assertTrue(api.latestOf(UUID.fromString(customer)).isEmpty());
        placed();
        String newest = placed();
        assertEquals(newest, api.latestOf(UUID.fromString(customer)).get().toString());
    }

    @Test
    void everyoneListsOnlyTheirOwnOrdersNewestFirst() {
        String first = assigned(), second = placed();
        assertEquals(List.of(second, first), listed(customer()));
        assertEquals(List.of(second, first), listed(restaurant()));
        assertEquals(List.of(first), listed(rider(rider)));
        assertEquals(List.of(), listed(rider(UUID.randomUUID().toString())));
        assertEquals(403, assertThrows(ApiException.class, () -> listed(admin())).status);
    }

    List<String> listed(Actor actor) {
        return queryService.ordersOf(actor).stream()
                .map(order -> order.get("id").toString())
                .toList();
    }

    @Test
    void aStatusIsReachedOnlyOnce() {
        String id = assigned();
        orderService.changeStatus(id, "PICKED_UP", "test", rider(rider));
        assertRefused(id, "PICKED_UP", rider(rider));
        orderService.changeStatus(id, "DELIVERED", "test", rider(rider));
        assertRefused(id, "DELIVERED", rider(rider));
        String cancelled = placed();
        orderService.changeStatus(cancelled, "CANCELLED", "test", customer());
        assertRefused(cancelled, "CANCELLED", customer());
    }

    void assertRefused(String id, String status, Actor actor) {
        var refused = assertThrows(ApiException.class, () -> orderService.changeStatus(id, status, "test", actor));
        assertEquals(409, refused.status);
        assertEquals("ILLEGAL_TRANSITION", refused.code);
    }

    @Test
    void thereIsAnEtaFromOrderingToDelivery() {
        long trip = Geo.seconds(0, 0, 0, .001) + 120;
        String id = placed();
        assertEquals(1260 + trip, eta(id));
        paid(id);
        orderService.changeStatus(id, "ACCEPTED", "test", restaurant());
        assertEquals(1140 + trip, eta(id), 5);
        orderService.changeStatus(id, "READY", "test", restaurant());
        assertEquals(240 + trip, eta(id));
        String cancelled = placed();
        orderService.changeStatus(cancelled, "CANCELLED", "test", admin());
        assertNull(queryService.tracking(cancelled).get("eta_seconds"));
    }

    @Test
    void aSilentRiderKeepsTheEtaOfTheLastKnownPosition() {
        String id = assigned();
        location.lat = .02;
        long online = eta(id);
        location.online = false;
        assertEquals(online, eta(id));
    }

    @Test
    void trafficCountsBeforeThereIsARider() {
        String id = placed();
        traffic.driving = OptionalLong.of(600);
        var read = queryService.view(id, customer());
        assertEquals(1260 + 600 + 120L, read.get("eta_seconds"));
        assertEquals("LIVE_TRAFFIC", read.get("eta_method"));
        assertEquals(List.of(new Geo.Point(0, 0), new Geo.Point(0, .001)), traffic.asked);
    }

    @Test
    void aStrangerCannotSpendTrafficCalls() {
        String id = placed();
        traffic.driving = OptionalLong.of(600);
        var stranger = new Actor(UUID.randomUUID().toString(), "customer", true, null);
        assertThrows(ApiException.class, () -> queryService.view(id, stranger));
        assertNull(traffic.asked);
    }

    @Test
    void theEtaCoversTheWholeRouteOfTheRider() {
        String id = assigned();
        traffic.driving = OptionalLong.of(1000);
        var live = queryService.tracking(id);
        assertEquals(1240L, live.get("eta_seconds"), "The drive and two stops.");
        assertEquals("LIVE_TRAFFIC", live.get("eta_method"));
        assertEquals(3, traffic.asked.size(), "The rider, the restaurant and the customer.");
        traffic.driving = OptionalLong.empty();
        assertEquals("DISTANCE_ESTIMATE", queryService.tracking(id).get("eta_method"));
    }

    long eta(String id) {
        return (long) queryService.tracking(id).get("eta_seconds");
    }

    @Test
    void aLateDeliveryKeepsTheStageThatCausedIt() {
        String id = placed();
        paid(id);
        orderService.changeStatus(id, "ACCEPTED", "test", restaurant());
        at(id, "createdAt", -50);
        at(id, "paidAt", -49);
        at(id, "acceptedAt", -48);
        at(id, "promisedDeliveryAt", -10);
        assertEquals(
                List.of("PREPARATION_DELAY", "DELIVERY_DELAY"),
                queryService.delays(id).get("delay_reasons"));
        orderService.changeStatus(id, "READY", "test", restaurant());
        dispatchTo(id, List.of(candidate(rider, 0)));
        dispatch.accept(rider, offer(id), rider(rider));
        deliver(id);
        var delays = queryService.delays(id);
        assertEquals(true, delays.get("is_late"));
        assertEquals(List.of("PREPARATION_DELAY", "DELIVERY_DELAY"), delays.get("delay_reasons"));
    }

    @Test
    void aPunctualDeliveryIsNotLateWhenAskedAboutLater() {
        String id = assigned();
        deliver(id);
        at(id, "deliveredAt", -30);
        at(id, "promisedDeliveryAt", -20);
        var delays = queryService.delays(id);
        assertEquals(false, delays.get("target_passed"));
        assertEquals(List.of("NOT_DELAYED"), delays.get("delay_reasons"));
    }

    @Test
    void operationsSeeStuckOrdersAndNoPunctualOnes() {
        String unpaid = placed(), unanswered = placed(), cooking = placed(), punctual = assigned();
        at(unpaid, "createdAt", -6);
        paid(unanswered);
        at(unanswered, "paidAt", -3);
        paid(cooking);
        orderService.changeStatus(cooking, "ACCEPTED", "test", restaurant());
        at(cooking, "acceptedAt", -25);
        at(punctual, "readyAt", -4);
        at(punctual, "promisedDeliveryAt", 20);
        var listed = new HashMap<String, Object>();
        for (var d : queryService.delayed(admin())) listed.put(Json.str(d.get("order_id")), d.get("delay_reasons"));
        assertEquals(List.of("PAYMENT_PENDING"), listed.get(unpaid));
        assertEquals(List.of("RESTAURANT_ACCEPTANCE_PENDING"), listed.get(unanswered));
        assertEquals(List.of("PREPARATION_DELAY"), listed.get(cooking));
        assertFalse(listed.containsKey(punctual));
        location.online = false;
        assertTrue(queryService.delayed(admin()).stream()
                .anyMatch(d -> punctual.equals(d.get("order_id"))
                        && List.of("RIDER_LOCATION_STALE").equals(d.get("delay_reasons"))));
    }
}
