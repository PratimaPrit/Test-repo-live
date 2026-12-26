package com.tomato.common;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.security.oauth2.core.*;
import org.springframework.stereotype.Component;
import javax.crypto.spec.SecretKeySpec;
import java.time.Instant;
import java.util.*;

@Component
public class Tokens {
    private final String actorKey,internalKey;
    public Tokens(@Value("${JWT_SECRET}")String actorKey,@Value("${INTERNAL_JWT_SECRET}")String internalKey) {
        if(actorKey.length()<32||internalKey.length()<32||actorKey.equals(internalKey)) throw new IllegalStateException("Distinct JWT keys of at least 32 characters are required.");
        this.actorKey=actorKey;this.internalKey=internalKey;
    }
    public String actor(String id,String role,boolean evaluation,int ttl) { return encode(actorKey,id,"tomato-api",role,evaluation,ttl); }
    public String internal(String source,String target) { return encode(internalKey,source,target,"internal",false,60); }
    private String encode(String key,String subject,String audience,String role,boolean evaluation,int ttl) {
        var encoder=new NimbusJwtEncoder(new ImmutableSecret<>(key.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        var claims=JwtClaimsSet.builder().issuer("tomato").subject(subject).audience(List.of(audience)).issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(ttl)).id(UUID.randomUUID().toString()).claim("role",role).claim("evaluation",evaluation).build();
        return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(),claims)).getTokenValue();
    }
    public Jwt verify(String token,boolean internal,String audience) {
        var key=new SecretKeySpec((internal?internalKey:actorKey).getBytes(java.nio.charset.StandardCharsets.UTF_8),"HmacSHA256");
        var decoder=NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(JwtValidators.createDefaultWithIssuer("tomato"),jwt->jwt.getAudience().contains(audience)?OAuth2TokenValidatorResult.success():OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token"))));
        return decoder.decode(token);
    }
}
