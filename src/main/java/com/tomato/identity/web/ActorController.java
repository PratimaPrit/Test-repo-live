package com.tomato.identity.web;

import com.tomato.common.*;
import com.tomato.common.security.Actor;
import com.tomato.identity.domain.*;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.*;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import java.util.*;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

@RestController
@Tag(name = "Accounts")
class ActorController {
    private final AccountService accountService;
    private final TestActorService testActorService;

    ActorController(AccountService accountService, TestActorService testActorService) {
        this.accountService = accountService;
        this.testActorService = testActorService;
    }

    @Operation(summary = "Create a restaurant or rider account")
    @ApiResponse(
            responseCode = "201",
            description = "Ready to use",
            content = @Content(schema = @Schema(implementation = ApiSchemas.ActorCreated.class)))
    @PostMapping("/api/admin/actors")
    @ResponseStatus(HttpStatus.CREATED)
    Map<String, Object> create(
            @RequestBody @Schema(implementation = ApiSchemas.NewActor.class) Map<String, Object> body,
            HttpServletRequest request) {
        Actor.from(request).require("admin");
        return accountService.createActor(body);
    }

    @Operation(summary = "Create test actors with tokens; riders start online near the given point")
    @ApiResponse(
            responseCode = "200",
            description = "The actors",
            content = @Content(schema = @Schema(implementation = ApiSchemas.EvalActors.class)))
    @PostMapping("/api/eval/actors")
    Map<String, Object> createForTests(
            @RequestBody @Schema(implementation = ApiSchemas.EvalRequest.class) Map<String, Object> body) {
        return testActorService.create(body);
    }
}
