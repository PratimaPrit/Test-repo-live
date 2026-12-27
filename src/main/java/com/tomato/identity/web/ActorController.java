package com.tomato.identity.web;

import com.tomato.common.security.*;
import com.tomato.identity.domain.*;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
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
    @ApiResponse(responseCode = "201", description = "Ready to use")
    @PostMapping("/api/admin/actors")
    @ResponseStatus(HttpStatus.CREATED)
    ActorCreated create(@RequestBody NewActor body, HttpServletRequest request) {
        Actor.from(request).require(Role.ADMIN);
        return accountService.createActor(body);
    }

    @Operation(summary = "Create test actors with tokens; riders start online near the given point")
    @ApiResponse(responseCode = "200", description = "The actors")
    @PostMapping("/api/eval/actors")
    TestActors createForTests(@RequestBody TestActorsRequest body) {
        return testActorService.create(body);
    }
}
