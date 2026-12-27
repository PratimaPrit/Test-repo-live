package com.tomato.common;

import static org.junit.jupiter.api.Assertions.*;

import com.tomato.common.security.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

class ValidationTest {
    @Test
    void forwardedAddressIsAcceptedOnlyFromConfiguredProxy() {
        var request = new MockHttpServletRequest();
        request.setRemoteAddr("192.0.2.10");
        request.addHeader("X-Real-IP", "198.51.100.42");
        assertEquals("192.0.2.10", ClientAddress.resolve(request, "127.0.0.1"));
        assertEquals("198.51.100.42", ClientAddress.resolve(request, "192.0.2.10"));
        request.removeHeader("X-Real-IP");
        request.addHeader("X-Real-IP", "spoofed.example");
        assertEquals("192.0.2.10", ClientAddress.resolve(request, "192.0.2.10"));
    }

    @Test
    void ownershipAndEnvironmentAreEnforced() {
        UUID me = UUID.randomUUID(), other = UUID.randomUUID(), restaurant = UUID.randomUUID();
        var a = new Actor(me, Role.CUSTOMER, false, null);
        a.order(new OrderParties(me, restaurant, null, false));
        assertThrows(ApiException.class, () -> a.order(new OrderParties(other, restaurant, null, false)));
        assertThrows(ApiException.class, () -> a.order(new OrderParties(me, restaurant, null, true)));
        assertThrows(ApiException.class, () -> a.require(Role.ADMIN));
        var rider = new Actor(me, Role.RIDER, false, null);
        assertThrows(ApiException.class, () -> rider.order(new OrderParties(other, restaurant, null, false)));
        new Actor(me, Role.ADMIN, false, null).order(new OrderParties(other, restaurant, null, true));
    }

    @Test
    void issuedTokensHaveExpectedRolesAndAudience() {
        var tokens = new Tokens("actor-key-for-testing-at-least-32-characters");
        var id = UUID.randomUUID();
        for (var role : Role.values())
            assertEquals(
                    role.code(),
                    tokens.verify(tokens.issue(id, role, false, 60)).getClaimAsString("role"));
        assertThrows(
                Exception.class,
                () -> tokens.verify(
                        new Tokens("another-key-for-testing-of-32-characters").issue(id, Role.ADMIN, false, 60)));
    }
}
