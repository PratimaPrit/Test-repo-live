package com.tomato.identity.web;

import com.tomato.common.Checks;
import com.tomato.identity.domain.*;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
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
    @ApiResponse(responseCode = "201", description = "Registered and signed in")
    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    Credentials register(@RequestBody NewCustomer body) {
        return accountService.register(body);
    }

    @Operation(summary = "Sign in")
    @ApiResponse(responseCode = "200", description = "Signed in")
    @PostMapping("/login")
    Credentials login(@RequestBody ApiSchemas.Login body) {
        Checks.valid(body);
        return accountService.login(body.email(), body.password());
    }

    @Operation(summary = "Exchange a refresh token; each works once")
    @ApiResponse(responseCode = "200", description = "New tokens")
    @PostMapping("/refresh")
    Credentials refresh(@RequestBody ApiSchemas.RefreshToken body) {
        return accountService.refresh(Checks.valid(body).refresh_token());
    }

    @Operation(summary = "Revoke a refresh token")
    @ApiResponse(responseCode = "204", description = "Revoked", content = @Content)
    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void logout(@RequestBody ApiSchemas.RefreshToken body) {
        accountService.logout(Checks.valid(body).refresh_token());
    }
}
