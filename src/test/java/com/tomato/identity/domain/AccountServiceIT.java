package com.tomato.identity.domain;

import static org.junit.jupiter.api.Assertions.*;

import com.tomato.PostgresTest;
import com.tomato.common.*;
import com.tomato.common.security.*;
import com.tomato.common.security.Role;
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

    static final String PASSWORD = "a-long-test-password";

    static String email() {
        return UUID.randomUUID() + "@test.example";
    }

    static NewActor restaurant(Double lat) {
        return new NewActor(Role.RESTAURANT, email(), PASSWORD, null, null, lat, 77.5);
    }

    static NewCustomer customer(String password) {
        return new NewCustomer(email(), password, null, null);
    }

    @Test
    void aNewRestaurantCanSignInAndTakeOrders() {
        var body = restaurant(12.9);
        var id = accountService.createActor(body).id();
        assertEquals(id, accountService.login(body.email(), body.password()).id());
        assertTrue(orders.hasRestaurant(id.uuid()));
        assertThrows(DataIntegrityViolationException.class, () -> accountService.createActor(body));
    }

    @Test
    void noAccountIsLeftWhenTheRestaurantIsRefused() {
        for (Double lat : Arrays.asList(89d, null)) {
            var body = restaurant(lat);
            assertEquals("lat", assertThrows(ApiException.class, () -> accountService.createActor(body)).field);
            assertTrue(accounts.findByEmail(body.email()).isEmpty());
        }
    }

    @Test
    void passwordsOfAccentedLettersMayBeShorterOnly() {
        assertEquals(
                "INVALID_PASSWORD",
                assertThrows(ApiException.class, () -> accountService.register(customer("é".repeat(37)))).code);
        assertNotNull(accountService.register(customer("é".repeat(36))).access_token());
    }

    @Test
    void riderCapacityHasLimits() {
        var rider = new NewActor(Role.RIDER, email(), PASSWORD, null, 0, null, null);
        assertEquals("capacity", assertThrows(ApiException.class, () -> accountService.createActor(rider)).field);
    }

    @Test
    void refreshTokensWorkOnceAndAnEmailHasOneAccount() {
        var body = customer(PASSWORD);
        var first = accountService.register(body);
        String token = first.refresh_token();
        assertEquals(first.id(), accountService.refresh(token).id());
        assertEquals(
                "INVALID_REFRESH_TOKEN", assertThrows(ApiException.class, () -> accountService.refresh(token)).code);
        assertThrows(DataIntegrityViolationException.class, () -> accountService.register(body));
    }
}
