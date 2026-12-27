package com.tomato.identity.web;

import com.tomato.common.*;
import com.tomato.identity.domain.AccountService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.*;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.*;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/auth")
@Tag(name = "Accounts")
class AuthController {
    private final AccountService accountService;

    AuthController(AccountService accountService) {
        this.accountService = accountService;
    }

    @Operation(summary = "Register a customer")
    @ApiResponse(
            responseCode = "201",
            description = "Registered and signed in",
            content = @Content(schema = @Schema(implementation = ApiSchemas.Credentials.class)))
    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    Map<String, Object> register(
            @RequestBody @Schema(implementation = ApiSchemas.Register.class) Map<String, Object> body) {
        return accountService.register(body);
    }

    @Operation(summary = "Sign in")
    @ApiResponse(
            responseCode = "200",
            description = "Signed in",
            content = @Content(schema = @Schema(implementation = ApiSchemas.Credentials.class)))
    @PostMapping("/login")
    Map<String, Object> login(@RequestBody @Schema(implementation = ApiSchemas.Login.class) Map<String, Object> body) {
        return accountService.login(Json.text(body, "email"), Json.text(body, "password"));
    }

    @Operation(summary = "Exchange a refresh token; each works once")
    @ApiResponse(
            responseCode = "200",
            description = "New tokens",
            content = @Content(schema = @Schema(implementation = ApiSchemas.Credentials.class)))
    @PostMapping("/refresh")
    Map<String, Object> refresh(
            @RequestBody @Schema(implementation = ApiSchemas.RefreshToken.class) Map<String, Object> body) {
        return accountService.refresh(Json.text(body, "refresh_token"));
    }

    @Operation(summary = "Revoke a refresh token")
    @ApiResponse(responseCode = "204", description = "Revoked", content = @Content)
    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void logout(@RequestBody @Schema(implementation = ApiSchemas.RefreshToken.class) Map<String, Object> body) {
        accountService.logout(Json.text(body, "refresh_token"));
    }
}
