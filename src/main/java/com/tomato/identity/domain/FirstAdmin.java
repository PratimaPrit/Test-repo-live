package com.tomato.identity.domain;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.*;
import org.springframework.stereotype.Component;

/** Creates the first administrator at startup. */
@Component
class FirstAdmin implements ApplicationRunner {
    private final AccountService accountService;
    private final String email;
    private final String password;

    FirstAdmin(
            AccountService accountService,
            @Value("${BOOTSTRAP_ADMIN_EMAIL:}") String email,
            @Value("${BOOTSTRAP_ADMIN_PASSWORD:}") String password) {
        this.accountService = accountService;
        this.email = email;
        this.password = password;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!email.isBlank() && !password.isBlank()) accountService.createFirstAdmin(email, password);
    }
}
