package com.tomato.fulfillment.web;

import com.tomato.common.id.*;
import com.tomato.common.security.Actor;
import com.tomato.fulfillment.domain.*;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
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
    @ApiResponse(responseCode = "200", description = "Open offers, oldest first")
    @GetMapping("/offers")
    ApiSchemas.Offers offers(@PathVariable RiderId id, HttpServletRequest request) {
        return new ApiSchemas.Offers(riderService.openOffers(id.uuid(), Actor.from(request)));
    }

    @Operation(summary = "Accept an offer within 30 seconds")
    @ApiResponse(responseCode = "200", description = "The rider has the order; repeating the call is safe")
    @PostMapping("/offers/{offerId}/accept")
    Acceptance accept(@PathVariable RiderId id, @PathVariable OfferId offerId, HttpServletRequest request) {
        return dispatchService.accept(id.uuid(), offerId.uuid(), Actor.from(request));
    }

    @Operation(summary = "Decline an offer")
    @ApiResponse(responseCode = "200", description = "The offer after the call")
    @PostMapping("/offers/{offerId}/reject")
    Rejection reject(@PathVariable RiderId id, @PathVariable OfferId offerId, HttpServletRequest request) {
        return dispatchService.reject(id.uuid(), offerId.uuid(), Actor.from(request));
    }

    @Operation(summary = "Slots a rider is using")
    @ApiResponse(responseCode = "200", description = "Counters and the records behind them")
    @GetMapping("/workload")
    Workload workload(@PathVariable RiderId id, HttpServletRequest request) {
        return riderService.workload(id.uuid(), Actor.from(request));
    }
}
