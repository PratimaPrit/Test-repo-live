package com.tomato.common.security;

import com.tomato.common.*;
import com.tomato.common.web.ErrorResponse;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import java.util.*;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/** Checks the token, rate limit and body size of every request. */
@Component
@Order(-100)
public class RequestFilter extends OncePerRequestFilter {
    private static final long MAX_BODY = 64 * 1024;

    @Value("${TRUSTED_PROXY_ADDRESSES:127.0.0.1,::1}")
    private String trustedProxies = "127.0.0.1,::1";

    @Value("${LOCATION_PINGS_PER_MINUTE:600}")
    private int locationLimit = 600;

    private final Tokens tokens;
    private final StringRedisTemplate redis;
    private final DefaultRedisScript<Long> limit = new DefaultRedisScript<>(
            "local n=redis.call('INCR',KEYS[1]); if n==1 then redis.call('EXPIRE',KEYS[1],60) end; return n",
            Long.class);

    public RequestFilter(Tokens tokens, StringRedisTemplate redis) {
        this.tokens = tokens;
        this.redis = redis;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        String requestId = UUID.randomUUID().toString();
        req.setAttribute("request_id", requestId);
        res.setHeader("X-Request-ID", requestId);
        MDC.put("request_id", requestId);
        try {
            String path = req.getRequestURI();
            Actor actor = null;
            if (!isPublic(path)) {
                actor = authenticate(req.getHeader("Authorization"));
                req.setAttribute("actor", actor);
            }
            if (overLimit(path, actor, req)) {
                res.setHeader("Retry-After", "60");
                throw new ApiException(429, "RATE_LIMITED", "Request rate exceeded.");
            }
            if (req.getContentLengthLong() > MAX_BODY) throw tooLarge();
            chain.doFilter(req.getHeader("Transfer-Encoding") == null ? req : new LimitedBody(req), res);
        } catch (ApiException e) {
            respond(res, e.status, ErrorResponse.of(e, requestId));
        } catch (DataAccessException e) {
            respond(res, 503, ErrorResponse.of("SERVICE_UNAVAILABLE", "Temporary infrastructure outage.", requestId));
        } finally {
            MDC.remove("request_id");
        }
    }

    private Actor authenticate(String header) {
        if (header == null || !header.startsWith("Bearer "))
            throw new ApiException(401, "UNAUTHORIZED", "Bearer token required.");
        String token = header.substring(7);
        try {
            var jwt = tokens.verify(token);
            return new Actor(
                    UUID.fromString(jwt.getSubject()),
                    Role.of(jwt.getClaimAsString("role")),
                    Boolean.TRUE.equals(jwt.getClaim("evaluation")),
                    token);
        } catch (Exception e) {
            throw new ApiException(401, "UNAUTHORIZED", "Invalid or expired token.");
        }
    }

    private boolean overLimit(String path, Actor actor, HttpServletRequest req) {
        String category;
        int cap;
        if (path.startsWith("/api/auth/")) {
            category = "login";
            cap = 30;
        } else if (path.equals("/api/eval/actors")) {
            category = "eval";
            cap = 120;
        } else if (actor == null) return false;
        else if (path.endsWith("/location")) {
            category = "location";
            cap = Math.max(1, locationLimit);
        } else if (path.endsWith("/offers")) {
            category = "offers";
            cap = 1200;
        } else if (path.equals("/api/support/ask")) {
            category = "ai";
            cap = 10;
        } else {
            category = "general";
            cap = 6000;
        }
        String who = actor == null
                ? ClientAddress.resolve(req, trustedProxies)
                : actor.id().toString();
        Long count = redis.execute(
                limit, List.of("rate:" + category + ":" + who + ":" + (System.currentTimeMillis() / 60000)));
        return count != null && count > cap;
    }

    /** Paths that need no token. */
    public static boolean isPublic(String p) {
        return p.equals("/health")
                || p.startsWith("/v3/api-docs")
                || p.startsWith("/swagger-ui")
                || p.equals("/docs")
                || p.startsWith("/ws/")
                || p.equals("/error")
                || p.equals("/api/eval/actors")
                || p.startsWith("/api/auth/")
                || p.equals("/api/payments/webhook");
    }

    private static ApiException tooLarge() {
        return new ApiException(413, "PAYLOAD_TOO_LARGE", "Request body exceeds 64 KiB.");
    }

    private static void respond(HttpServletResponse res, int status, ErrorResponse body) throws IOException {
        if (res.isCommitted()) return;
        res.setStatus(status);
        res.setContentType("application/json");
        res.getWriter().write(Json.write(body));
    }

    /** Counts the bytes of a body. */
    private static class LimitedBody extends HttpServletRequestWrapper {
        LimitedBody(HttpServletRequest request) {
            super(request);
        }

        @Override
        public ServletInputStream getInputStream() throws IOException {
            var in = super.getInputStream();
            return new ServletInputStream() {
                long read;

                private int count(int n) {
                    if (n > 0 && (read += n) > MAX_BODY) throw tooLarge();
                    return n;
                }

                @Override
                public int read() throws IOException {
                    int b = in.read();
                    if (b >= 0) count(1);
                    return b;
                }

                @Override
                public int read(byte[] buffer, int offset, int length) throws IOException {
                    return count(in.read(buffer, offset, length));
                }

                @Override
                public boolean isFinished() {
                    return in.isFinished();
                }

                @Override
                public boolean isReady() {
                    return in.isReady();
                }

                @Override
                public void setReadListener(ReadListener listener) {
                    in.setReadListener(listener);
                }
            };
        }
    }
}
