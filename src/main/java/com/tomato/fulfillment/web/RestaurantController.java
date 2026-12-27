package com.tomato.fulfillment.web;

import com.tomato.common.security.Actor;
import com.tomato.fulfillment.domain.RestaurantService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.*;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import java.util.*;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/restaurants/{id}/menu")
@Tag(name = "Restaurants")
class RestaurantController {
    private final RestaurantService restaurantService;

    RestaurantController(RestaurantService restaurantService) {
        this.restaurantService = restaurantService;
    }

    @Operation(summary = "Read a menu")
    @ApiResponse(
            responseCode = "200",
            description = "The menu",
            content = @Content(schema = @Schema(implementation = ApiSchemas.Menu.class)))
    @GetMapping
    Map<String, Object> menu(@PathVariable String id, HttpServletRequest request) {
        return restaurantService.menu(id, Actor.from(request));
    }

    @Operation(summary = "Add a menu item")
    @ApiResponse(
            responseCode = "201",
            description = "Item added",
            content = @Content(schema = @Schema(implementation = ApiSchemas.Created.class)))
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    Map<String, Object> addItem(
            @PathVariable String id,
            @RequestBody @Schema(implementation = ApiSchemas.NewMenuItem.class) Map<String, Object> body,
            HttpServletRequest request) {
        return restaurantService.addItem(id, body, Actor.from(request));
    }

    @Operation(summary = "Change a menu item")
    @ApiResponse(
            responseCode = "200",
            description = "Item changed",
            content = @Content(schema = @Schema(implementation = ApiSchemas.Created.class)))
    @PatchMapping("/{itemId}")
    Map<String, Object> changeItem(
            @PathVariable String id,
            @PathVariable String itemId,
            @RequestBody @Schema(implementation = ApiSchemas.MenuItemChange.class) Map<String, Object> body,
            HttpServletRequest request) {
        return restaurantService.changeItem(id, itemId, body, Actor.from(request));
    }
}
