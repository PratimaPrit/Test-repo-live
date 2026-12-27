package com.tomato.fulfillment.web;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import com.tomato.common.web.Docs.Point;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;

/** The JSON of this module, for the API docs. */
final class ApiSchemas {
    private ApiSchemas() {}

    record CreateOrder(
            @Schema(requiredMode = REQUIRED) UUID restaurant_id,

            @Schema(description = "Required for live orders. Test orders may send only a total.")
            List<CartItem> items,

            @Schema(
                    description = "INR, test orders only. Must match the prices when items are sent with prices.",
                    example = "250")
            BigDecimal total,

            @Schema(requiredMode = REQUIRED) Point delivery_location,

            @Schema(description = "Required for live orders")
            String delivery_address,

            @Schema(maxLength = 500) String notes) {}

    record CartItem(
            @Schema(description = "Required for live orders")
            UUID menu_item_id,

            @Schema(description = "Test orders only, for an item that is not on the menu", example = "Masala dosa")
            String name,

            @Schema(description = "Test orders only, with name", example = "250")
            BigDecimal price,

            @Schema(minimum = "1", maximum = "20", defaultValue = "1")
            int quantity) {}

    record OrderItem(
            @Schema(nullable = true) UUID menu_item_id,
            String name,
            int quantity,
            @Schema(nullable = true) BigDecimal unit_price) {}

    record Order(
            UUID id,

            @Schema(allowableValues = {"PLACED", "ACCEPTED", "READY", "PICKED_UP", "DELIVERED", "CANCELLED"})
            String status,

            @Schema(example = "250.00") BigDecimal total,
            @Schema(example = "INR") String currency,

            @Schema(allowableValues = {"PENDING", "SUCCEEDED"})
            String payment_status,

            @Schema(allowableValues = {"NOT_REQUIRED", "PENDING", "SUCCEEDED"})
            String refund_status,

            UUID customer_id,
            UUID restaurant_id,
            @Schema(nullable = true) UUID rider_id,
            Point delivery_location,
            String delivery_address,
            List<OrderItem> items,

            @Schema(nullable = true, description = "Seconds until delivery. Null for a cancelled order.")
            Long eta_seconds,

            @Schema(
                    allowableValues = {"LIVE_TRAFFIC", "DISTANCE_ESTIMATE"},
                    description = "Show \"©TomTom\" next to an ETA with LIVE_TRAFFIC")
            String eta_method,

            Instant promised_delivery_at,
            long version,
            boolean evaluation,
            Instant created_at,
            Instant updated_at,

            @Schema(nullable = true, description = "Only when reading a single order")
            RiderPosition rider) {}

    record Orders(List<Order> orders) {}

    record RiderPosition(
            UUID rider_id,
            Double lat,
            Double lng,
            Instant observed_at,

            @Schema(description = "False after 60 seconds without a ping")
            boolean online,

            boolean stale) {}

    record StatusChange(
            @Schema(
                    requiredMode = REQUIRED,
                    allowableValues = {"ACCEPTED", "READY", "PICKED_UP", "DELIVERED", "CANCELLED"})
            String status,

            String reason) {}

    record Offers(List<Offer> offers) {}

    record Offer(UUID offer_id, UUID order_id) {}

    record Acceptance(
            UUID offer_id,
            UUID order_id,
            UUID rider_id,
            @Schema(example = "ACCEPTED") String assignment_status,
            Instant assigned_at) {}

    record Rejection(
            UUID offer_id,

            @Schema(allowableValues = {"ACCEPTED", "EXPIRED", "REJECTED", "REVOKED"})
            String status) {}

    record Workload(
            int capacity,

            @Schema(description = "Slots held by open offers")
            int reserved,

            @Schema(description = "Orders accepted and not delivered")
            int assigned,

            long pending_offers,
            long active_assignments) {}

    record AssignmentAudit(long active_assignments, long total_assignments) {}

    record Reassign(@Schema(requiredMode = REQUIRED) String reason) {}

    record Menu(List<MenuItem> items) {}

    record MenuItem(UUID id, String name, BigDecimal price, String currency, boolean available) {}

    record NewMenuItem(
            @Schema(requiredMode = REQUIRED, maxLength = 200)
            String name,

            @Schema(requiredMode = REQUIRED, example = "125.00")
            BigDecimal price) {}

    record MenuItemChange(@Schema(maxLength = 200) String name, BigDecimal price, Boolean available) {}

    record Created(UUID id) {}

    record Delays(List<Delay> orders) {}

    record Delay(
            UUID order_id,

            @Schema(allowableValues = {"PLACED", "ACCEPTED", "READY", "PICKED_UP", "DELIVERED", "CANCELLED"})
            String status,

            boolean is_late,
            boolean target_passed,

            @Schema(
                    allowableValues = {
                        "PAYMENT_PENDING",
                        "RESTAURANT_ACCEPTANCE_PENDING",
                        "PREPARATION_DELAY",
                        "NO_AVAILABLE_RIDER",
                        "OFFER_TIMEOUT",
                        "RIDER_LOCATION_STALE",
                        "DELIVERY_DELAY",
                        "NOT_DELAYED"
                    })
            List<String> delay_reasons,

            Instant as_of,
            long order_version) {}
}
