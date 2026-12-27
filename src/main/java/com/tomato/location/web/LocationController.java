package com.tomato.location.web;

import com.tomato.common.security.Actor;
import com.tomato.location.domain.LocationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.*;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import java.util.*;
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
    @ApiResponse(
            responseCode = "200",
            description = "Position stored",
            content = @Content(schema = @Schema(implementation = ApiSchemas.PingReceived.class)))
    @PostMapping("/api/riders/{id}/location")
    Map<String, Object> ping(
            @PathVariable String id,
            @RequestBody @Schema(implementation = ApiSchemas.Ping.class) Map<String, Object> body,
            HttpServletRequest request) {
        var rider = Actor.from(request);
        rider.require("rider");
        rider.self(id);
        return locationService.save(id, rider.evaluation(), body);
    }
}
