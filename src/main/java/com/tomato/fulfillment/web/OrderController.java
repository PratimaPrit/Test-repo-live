package com.tomato.fulfillment.web;

import com.tomato.common.Checks;
import com.tomato.common.id.*;
import com.tomato.common.security.Actor;
import com.tomato.fulfillment.*;
import com.tomato.fulfillment.domain.*;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

@RestController
@Tag(name = "Orders")
class OrderController {
    private final OrderPlacementService placementService;
    private final OrderService orderService;
    private final OrderQueryService queryService;

    OrderController(OrderPlacementService placementService, OrderService orderService, OrderQueryService queryService) {
        this.placementService = placementService;
        this.orderService = orderService;
        this.queryService = queryService;
    }

    @Operation(summary = "Place an order")
    @ApiResponse(responseCode = "201", description = "Order placed")
    @ApiResponse(responseCode = "200", description = "The order this Idempotency-Key already created")
    @PostMapping("/api/orders")
    ResponseEntity<OrderView> place(
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestBody CreateOrder body,
            HttpServletRequest request) {
        var placed = placementService.place(Actor.from(request), idempotencyKey, body);
        return ResponseEntity.status(placed.replay() ? HttpStatus.OK : HttpStatus.CREATED)
                .body(placed.order());
    }

    @Operation(summary = "Your newest 50 orders, as customer, restaurant or rider")
    @ApiResponse(responseCode = "200", description = "The orders, newest first")
    @GetMapping("/api/orders")
    ApiSchemas.Orders list(HttpServletRequest request) {
        return new ApiSchemas.Orders(queryService.ordersOf(Actor.from(request)));
    }

    @Operation(summary = "Read an order with its rider and ETA")
    @ApiResponse(responseCode = "200", description = "The order")
    @GetMapping("/api/orders/{id}")
    TrackedOrder get(@PathVariable OrderId id, HttpServletRequest request) {
        return queryService.tracking(id.uuid(), Actor.from(request));
    }

    @Operation(summary = "Move an order: PLACED, ACCEPTED, READY, PICKED_UP, DELIVERED, or CANCELLED before READY")
    @ApiResponse(responseCode = "200", description = "The order in its new status")
    @PostMapping("/api/orders/{id}/status")
    OrderView changeStatus(
            @PathVariable OrderId id, @RequestBody ApiSchemas.StatusChange body, HttpServletRequest request) {
        Checks.valid(body);
        return orderService.changeStatus(id.uuid(), body.status(), body.reason(), Actor.from(request));
    }

    @Operation(summary = "Count the assignments of an order")
    @ApiResponse(responseCode = "200", description = "Never more than one is active")
    @GetMapping("/api/orders/{id}/assignment-audit")
    AssignmentAudit assignmentAudit(@PathVariable OrderId id, HttpServletRequest request) {
        return queryService.assignmentAudit(id.uuid(), Actor.from(request));
    }

    @Operation(summary = "Delayed orders with their classified reasons")
    @ApiResponse(responseCode = "200", description = "Unfinished orders that are late or stuck in a stage")
    @GetMapping("/api/admin/delays")
    ApiSchemas.Delays delays(HttpServletRequest request) {
        return new ApiSchemas.Delays(queryService.delayed(Actor.from(request)));
    }
}
