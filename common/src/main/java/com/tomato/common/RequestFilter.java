package com.tomato.common;

import jakarta.servlet.*;
import jakarta.servlet.http.*;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.stereotype.Component;
import org.springframework.core.annotation.Order;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.slf4j.MDC;
import java.io.IOException;
import java.util.*;

@Component @Order(-100)
public class RequestFilter extends OncePerRequestFilter {
    @Value("${TRUSTED_PROXY_ADDRESSES:127.0.0.1,::1}") private String trustedProxies;
    @Value("${LOCATION_PINGS_PER_MINUTE:600}") private int locationLimit;
    private final Tokens tokens; private final String service; private final StringRedisTemplate redis;
    private final DefaultRedisScript<Long> limit=new DefaultRedisScript<>("local n=redis.call('INCR',KEYS[1]); if n==1 then redis.call('EXPIRE',KEYS[1],60) end; return n",Long.class);
    public RequestFilter(Tokens tokens,StringRedisTemplate redis,@Value("${spring.application.name}")String service) { this.tokens=tokens;this.redis=redis;this.service=service; }
    @Override protected void doFilterInternal(HttpServletRequest req,HttpServletResponse res,FilterChain chain) throws ServletException,IOException {
        String requestId=UUID.randomUUID().toString();req.setAttribute("request_id",requestId);res.setHeader("X-Request-ID",requestId);MDC.put("request_id",requestId);
        try {
            String p=req.getRequestURI(); boolean internal=p.startsWith("/internal/");
            Actor actor=null;
            if(!isPublic(p) || req.getHeader("Authorization")!=null) {
                String auth=req.getHeader("Authorization");
                if(auth==null||!auth.startsWith("Bearer ")) throw new ApiException(401,"UNAUTHORIZED","Bearer token required.");
                try { var jwt=tokens.verify(auth.substring(7),internal,internal?service:"tomato-api");
                    actor=new Actor(jwt.getSubject(),jwt.getClaimAsString("role"),Boolean.TRUE.equals(jwt.getClaim("evaluation")),auth.substring(7));req.setAttribute("actor",actor);
                    if(internal) actor.require("internal");
                } catch(ApiException e){throw e;} catch(Exception e){throw new ApiException(401,"UNAUTHORIZED","Invalid or expired token.");}
            }
            if(!internal && (actor!=null||p.startsWith("/api/auth/")||p.equals("/api/eval/actors"))) {
                int cap=p.endsWith("/location")?Math.max(1,locationLimit):p.endsWith("/offers")?120:p.equals("/api/support/ask")?10:p.startsWith("/api/auth/")||p.equals("/api/eval/actors")?10:600;
                String who=actor==null?ClientAddress.resolve(req,trustedProxies):actor.id();
                String category=p.endsWith("/location")?"location":p.endsWith("/offers")?"offers":p.equals("/api/support/ask")?"ai":p.startsWith("/api/auth/")?"login":p.equals("/api/eval/actors")?"eval":"general";
                Long count=redis.execute(limit,List.of("rate:"+service+":"+category+":"+who+":"+(System.currentTimeMillis()/60000)));
                if(count!=null&&count>cap) {res.setHeader("Retry-After","60");throw new ApiException(429,"RATE_LIMITED","Request rate exceeded.");}
            }
            chain.doFilter(req,res);
        } catch(ApiException e) { respond(res,e.status,Errors.body(e.code,e.getMessage(),e.field,requestId)); }
        catch(org.springframework.data.redis.RedisConnectionFailureException e) { respond(res,503,Errors.body("SERVICE_UNAVAILABLE","Temporary infrastructure outage.",requestId)); }
        finally {MDC.remove("request_id");}
    }
    /** Paths that need no token. */
    static boolean isPublic(String p) { return p.startsWith("/actuator/health")||p.startsWith("/health/")||p.startsWith("/v3/api-docs")||p.startsWith("/swagger-ui")||p.equals("/docs")||p.startsWith("/ws/")||p.startsWith("/checkout")||p.equals("/error")||p.equals("/api/eval/actors")||p.startsWith("/api/auth/")||p.equals("/api/payments/webhook")||p.equals("/api/payments/cashfree/webhook"); }
    private void respond(HttpServletResponse res,int status,Map<String,Object> body) throws IOException {if(res.isCommitted())return;res.setStatus(status);res.setContentType("application/json");res.getWriter().write(Json.write(body));}
}
