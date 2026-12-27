package com.tomato.fulfillment.web;

import com.tomato.common.id.*;
import com.tomato.common.security.Actor;
import com.tomato.fulfillment.domain.*;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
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
    @ApiResponse(responseCode = "200", description = "The menu")
    @GetMapping
    ApiSchemas.Menu menu(@PathVariable RestaurantId id, HttpServletRequest request) {
        return new ApiSchemas.Menu(restaurantService.menu(id.uuid(), Actor.from(request)));
    }

    @Operation(summary = "Add a menu item")
    @ApiResponse(responseCode = "201", description = "Item added")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    ApiSchemas.Created addItem(
            @PathVariable RestaurantId id, @RequestBody NewMenuItem body, HttpServletRequest request) {
        return new ApiSchemas.Created(restaurantService.addItem(id.uuid(), body, Actor.from(request)));
    }

    @Operation(summary = "Change a menu item")
    @ApiResponse(responseCode = "200", description = "Item changed")
    @PatchMapping("/{itemId}")
    ApiSchemas.Created changeItem(
            @PathVariable RestaurantId id,
            @PathVariable MenuItemId itemId,
            @RequestBody MenuItemChange body,
            HttpServletRequest request) {
        restaurantService.changeItem(id.uuid(), itemId.uuid(), body, Actor.from(request));
        return new ApiSchemas.Created(itemId);
    }
}
