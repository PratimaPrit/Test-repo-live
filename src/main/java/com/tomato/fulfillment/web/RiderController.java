package com.tomato.fulfillment.web;

import com.tomato.common.security.Actor;
import com.tomato.fulfillment.domain.*;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.*;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import java.util.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/riders/{id}")
@Tag(name = "Riders")
class RiderController {
    private final RiderService riderService;
    private final DispatchService dispatchService;

    RiderController(RiderService riderService, DispatchService dispatchService) {
        this.riderService = riderService;
        this.dispatchService = dispatchService;
    }

    @Operation(summary = "Offers the rider can still accept")
    @ApiResponse(
            responseCode = "200",
            description = "Open offers, oldest first",
            content = @Content(schema = @Schema(implementation = ApiSchemas.Offers.class)))
    @GetMapping("/offers")
    Map<String, Object> offers(@PathVariable String id, HttpServletRequest request) {
        return riderService.openOffers(id, Actor.from(request));
    }

    @Operation(summary = "Accept an offer within 30 seconds")
    @ApiResponse(
            responseCode = "200",
            description = "The rider has the order; repeating the call is safe",
            content = @Content(schema = @Schema(implementation = ApiSchemas.Acceptance.class)))
    @PostMapping("/offers/{offerId}/accept")
    Map<String, Object> accept(@PathVariable String id, @PathVariable String offerId, HttpServletRequest request) {
        return dispatchService.accept(id, offerId, Actor.from(request));
    }

    @Operation(summary = "Decline an offer")
    @ApiResponse(
            responseCode = "200",
            description = "The offer after the call",
            content = @Content(schema = @Schema(implementation = ApiSchemas.Rejection.class)))
    @PostMapping("/offers/{offerId}/reject")
    Map<String, Object> reject(@PathVariable String id, @PathVariable String offerId, HttpServletRequest request) {
        return dispatchService.reject(id, offerId, Actor.from(request));
    }

    @Operation(summary = "Slots a rider is using")
    @ApiResponse(
            responseCode = "200",
            description = "Counters and the records behind them",
            content = @Content(schema = @Schema(implementation = ApiSchemas.Workload.class)))
    @GetMapping("/workload")
    Map<String, Object> workload(@PathVariable String id, HttpServletRequest request) {
        return riderService.workload(id, Actor.from(request));
    }
}
