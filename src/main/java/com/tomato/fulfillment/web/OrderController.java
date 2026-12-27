package com.tomato.fulfillment.web;

import com.tomato.common.Json;
import com.tomato.common.security.Actor;
import com.tomato.fulfillment.domain.*;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.*;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import java.util.*;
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
    @ApiResponse(
            responseCode = "201",
            description = "Order placed",
            content = @Content(schema = @Schema(implementation = ApiSchemas.Order.class)))
    @ApiResponse(
            responseCode = "200",
            description = "The order this Idempotency-Key already created",
            content = @Content(schema = @Schema(implementation = ApiSchemas.Order.class)))
    @PostMapping("/api/orders")
    ResponseEntity<Map<String, Object>> place(
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestBody @Schema(implementation = ApiSchemas.CreateOrder.class) Map<String, Object> body,
            HttpServletRequest request) {
        var placed = placementService.place(Actor.from(request), idempotencyKey, body);
        return ResponseEntity.status(placed.replay() ? HttpStatus.OK : HttpStatus.CREATED)
                .body(placed.order());
    }

    @Operation(summary = "Your newest 50 orders, as customer, restaurant or rider")
    @ApiResponse(
            responseCode = "200",
            description = "The orders, newest first",
            content = @Content(schema = @Schema(implementation = ApiSchemas.Orders.class)))
    @GetMapping("/api/orders")
    Map<String, Object> list(HttpServletRequest request) {
        return Json.map("orders", queryService.ordersOf(Actor.from(request)));
    }

    @Operation(summary = "Read an order with its rider and ETA")
    @ApiResponse(
            responseCode = "200",
            description = "The order",
            content = @Content(schema = @Schema(implementation = ApiSchemas.Order.class)))
    @GetMapping("/api/orders/{id}")
    Map<String, Object> get(@PathVariable String id, HttpServletRequest request) {
        return queryService.view(id, Actor.from(request));
    }

    @Operation(summary = "Move an order: PLACED, ACCEPTED, READY, PICKED_UP, DELIVERED, or CANCELLED before READY")
    @ApiResponse(
            responseCode = "200",
            description = "The order in its new status",
            content = @Content(schema = @Schema(implementation = ApiSchemas.Order.class)))
    @PostMapping("/api/orders/{id}/status")
    Map<String, Object> changeStatus(
            @PathVariable String id,
            @RequestBody @Schema(implementation = ApiSchemas.StatusChange.class) Map<String, Object> body,
            HttpServletRequest request) {
        return orderService.changeStatus(
                id, Json.text(body, "status"), Json.nullableText(body, "reason", 500), Actor.from(request));
    }

    @Operation(summary = "Count the assignments of an order")
    @ApiResponse(
            responseCode = "200",
            description = "Never more than one is active",
            content = @Content(schema = @Schema(implementation = ApiSchemas.AssignmentAudit.class)))
    @GetMapping("/api/orders/{id}/assignment-audit")
    Map<String, Object> assignmentAudit(@PathVariable String id, HttpServletRequest request) {
        return queryService.assignmentAudit(id, Actor.from(request));
    }

    @Operation(summary = "Take a READY order back and dispatch it again")
    @ApiResponse(
            responseCode = "200",
            description = "The order",
            content = @Content(schema = @Schema(implementation = ApiSchemas.Order.class)))
    @PostMapping("/api/admin/orders/{id}/reassign")
    Map<String, Object> reassign(
            @PathVariable String id,
            @RequestBody @Schema(implementation = ApiSchemas.Reassign.class) Map<String, Object> body,
            HttpServletRequest request) {
        return orderService.reassign(id, Json.text(body, "reason"), Actor.from(request));
    }

    @Operation(summary = "Delayed orders with their classified reasons")
    @ApiResponse(
            responseCode = "200",
            description = "Unfinished orders that are late or stuck in a stage",
            content = @Content(schema = @Schema(implementation = ApiSchemas.Delays.class)))
    @GetMapping("/api/admin/delays")
    Map<String, Object> delays(HttpServletRequest request) {
        return Json.map("orders", queryService.delayed(Actor.from(request)));
    }
}
