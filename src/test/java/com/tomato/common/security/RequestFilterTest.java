package com.tomato.common.security;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.mock.web.*;

class RequestFilterTest {
    final Tokens tokens = new Tokens("actor-key-for-testing-at-least-32-characters");
    final AtomicBoolean handled = new AtomicBoolean();

    int status(MockHttpServletRequest request) throws Exception {
        handled.set(false);
        var response = new MockHttpServletResponse();
        new RequestFilter(tokens, mock(StringRedisTemplate.class)).doFilter(request, response, (req, res) -> {
            req.getInputStream().readAllBytes();
            handled.set(true);
        });
        assertEquals(response.getStatus() == 200, handled.get());
        return response.getStatus();
    }

    MockHttpServletRequest request(String path, String token) {
        var request = new MockHttpServletRequest("POST", path);
        if (token != null) request.addHeader("Authorization", "Bearer " + token);
        return request;
    }

    @Test
    void anUnusableTokenDoesNotKeepAClientFromRenewingIt() throws Exception {
        String unusable = "no-longer-valid";
        assertEquals(200, status(request("/api/auth/refresh", unusable)));
        assertEquals(200, status(request("/api/payments/webhook", unusable)));
        assertEquals(401, status(request("/api/orders", unusable)));
        assertEquals(401, status(request("/api/orders", null)));
    }

    @Test
    void healthNeedsNoToken() throws Exception {
        assertEquals(200, status(request("/health", null)));
    }

    @Test
    void bodiesAreLimitedWithOrWithoutAnAnnouncedSize() throws Exception {
        var announced = request("/api/payments/webhook", null);
        announced.setContent(new byte[65 * 1024]);
        assertEquals(413, status(announced));
        var chunked = new MockHttpServletRequest("POST", "/api/payments/webhook") {
            @Override
            public long getContentLengthLong() {
                return -1;
            }
        };
        chunked.addHeader("Transfer-Encoding", "chunked");
        chunked.setContent(new byte[65 * 1024]);
        assertEquals(413, status(chunked));
        chunked.setContent(new byte[64 * 1024]);
        assertEquals(200, status(chunked));
    }
}
