package com.tomato.location.web;

import com.tomato.common.id.RiderId;
import com.tomato.common.security.*;
import com.tomato.location.Ping;
import com.tomato.location.domain.*;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.*;

@RestController
@Tag(name = "Rider locations")
class LocationController {
    private final LocationService locationService;

    LocationController(LocationService locationService) {
        this.locationService = locationService;
    }

    @Operation(
            summary = "Report the position of a rider, every 5 seconds; after 60 silent seconds the rider is offline")
    @ApiResponse(responseCode = "200", description = "Position stored")
    @PostMapping("/api/riders/{id}/location")
    PingReceived ping(@PathVariable RiderId id, @RequestBody Ping ping, HttpServletRequest request) {
        var rider = Actor.from(request);
        rider.require(Role.RIDER);
        rider.self(id.uuid());
        return locationService.save(id.uuid(), rider.evaluation(), ping);
    }
}
