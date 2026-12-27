package com.tomato.common.security;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.*;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.oauth2.core.*;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.stereotype.Component;

/** Creates and checks access tokens. */
@Component
public class Tokens {
    private static final String AUDIENCE = "tomato-api";
    private final JwtEncoder encoder;
    private final JwtDecoder decoder;

    public Tokens(@Value("${JWT_SECRET}") String secret) {
        if (secret.length() < 32) throw new IllegalStateException("JWT_SECRET must have at least 32 characters.");
        byte[] key = secret.getBytes(StandardCharsets.UTF_8);
        encoder = new NimbusJwtEncoder(new ImmutableSecret<>(key));
        var nimbus = NimbusJwtDecoder.withSecretKey(new SecretKeySpec(key, "HmacSHA256"))
                .macAlgorithm(MacAlgorithm.HS256)
                .build();
        nimbus.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefaultWithIssuer("tomato"),
                jwt -> jwt.getAudience().contains(AUDIENCE)
                        ? OAuth2TokenValidatorResult.success()
                        : OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token"))));
        decoder = nimbus;
    }

    public String issue(UUID id, Role role, boolean evaluation, int ttl) {
        var now = Instant.now();
        var claims = JwtClaimsSet.builder()
                .issuer("tomato")
                .subject(id.toString())
                .audience(List.of(AUDIENCE))
                .issuedAt(now)
                .expiresAt(now.plusSeconds(ttl))
                .id(UUID.randomUUID().toString())
                .claim("role", role.code())
                .claim("evaluation", evaluation)
                .build();
        return encoder.encode(JwtEncoderParameters.from(
                        JwsHeader.with(MacAlgorithm.HS256).build(), claims))
                .getTokenValue();
    }

    public Jwt verify(String token) {
        return decoder.decode(token);
    }
}
