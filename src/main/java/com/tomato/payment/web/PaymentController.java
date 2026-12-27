package com.tomato.payment.web;

import com.tomato.common.security.Actor;
import com.tomato.payment.domain.*;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.*;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import java.util.*;
import org.springframework.web.bind.annotation.*;

@RestController
@Tag(name = "Payments")
class PaymentController {
    private final PaymentService paymentService;

    PaymentController(PaymentService paymentService) {
        this.paymentService = paymentService;
    }

    @Operation(summary = "Payment and refund state of an order")
    @ApiResponse(
            responseCode = "200",
            description = "The state",
            content = @Content(schema = @Schema(implementation = ApiSchemas.PaymentStatus.class)))
    @GetMapping("/api/orders/{id}/payment")
    Map<String, Object> status(@PathVariable String id, HttpServletRequest request) {
        return paymentService.status(id, Actor.from(request));
    }
}
