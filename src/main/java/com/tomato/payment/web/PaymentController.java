package com.tomato.payment.web;

import com.tomato.common.id.OrderId;
import com.tomato.common.security.Actor;
import com.tomato.payment.domain.*;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.*;

@RestController
@Tag(name = "Payments")
class PaymentController {
    private final PaymentService paymentService;

    PaymentController(PaymentService paymentService) {
        this.paymentService = paymentService;
    }

    @Operation(summary = "Payment and refund state of an order")
    @ApiResponse(responseCode = "200", description = "The state")
    @GetMapping("/api/orders/{id}/payment")
    PaymentReport status(@PathVariable OrderId id, HttpServletRequest request) {
        return paymentService.status(id.uuid(), Actor.from(request));
    }
}
