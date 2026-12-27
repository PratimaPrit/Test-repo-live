package com.tomato.identity.domain;

import static org.junit.jupiter.api.Assertions.*;

import com.tomato.PostgresTest;
import com.tomato.common.*;
import com.tomato.common.security.Tokens;
import com.tomato.fulfillment.domain.TestOrders;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.*;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;

@Import({TestOrders.class, AccountService.class, AccountServiceIT.Security.class})
class AccountServiceIT extends PostgresTest {
    @TestConfiguration
    static class Security {
        @Bean
        Tokens tokens() {
            return new Tokens("actor-key-for-testing-at-least-32-characters");
        }

        @Bean
        PasswordEncoder passwords() {
            return PasswordEncoderFactories.createDelegatingPasswordEncoder();
        }
    }

    @Autowired
    AccountService accountService;

    @Autowired
    AccountRepository accounts;

    @Autowired
    TestOrders orders;

    Map<String, Object> restaurant(double lat) {
        return Json.map(
                "role",
                "restaurant",
                "email",
                UUID.randomUUID() + "@test.example",
                "password",
                "a-long-test-password",
                "lat",
                lat,
                "lng",
                77.5);
    }

    @Test
    void aNewRestaurantCanSignInAndTakeOrders() {
        var body = restaurant(12.9);
        UUID id = (UUID) accountService.createActor(body).get("id");
        assertEquals(
                id,
                accountService
                        .login((String) body.get("email"), (String) body.get("password"))
                        .get("id"));
        assertTrue(orders.hasRestaurant(id));
        assertThrows(DataIntegrityViolationException.class, () -> accountService.createActor(body));
    }

    @Test
    void noAccountIsLeftWhenTheRestaurantIsRefused() {
        var body = restaurant(89);
        assertEquals("lat", assertThrows(ApiException.class, () -> accountService.createActor(body)).field);
        assertTrue(accounts.findByEmail(Json.str(body.get("email"))).isEmpty());
    }

    @Test
    void passwordsOfAccentedLettersMayBeShorterOnly() {
        var body = Json.map("email", UUID.randomUUID() + "@test.example", "password", "é".repeat(37));
        assertEquals("INVALID_PASSWORD", assertThrows(ApiException.class, () -> accountService.register(body)).code);
        body.put("password", "é".repeat(36));
        assertNotNull(accountService.register(body).get("access_token"));
    }

    @Test
    void riderCapacityHasLimits() {
        assertEquals(
                "capacity",
                assertThrows(
                                ApiException.class,
                                () -> accountService.createActor(Json.map(
                                        "role",
                                        "rider",
                                        "email",
                                        UUID.randomUUID() + "@test.example",
                                        "password",
                                        "a-long-test-password",
                                        "capacity",
                                        0)))
                        .field);
    }

    @Test
    void refreshTokensWorkOnceAndAnEmailHasOneAccount() {
        var body = Json.map("email", UUID.randomUUID() + "@test.example", "password", "a-long-test-password");
        var first = accountService.register(body);
        String token = (String) first.get("refresh_token");
        assertEquals(first.get("id"), accountService.refresh(token).get("id"));
        assertEquals(
                "INVALID_REFRESH_TOKEN", assertThrows(ApiException.class, () -> accountService.refresh(token)).code);
        assertThrows(DataIntegrityViolationException.class, () -> accountService.register(body));
    }
}
