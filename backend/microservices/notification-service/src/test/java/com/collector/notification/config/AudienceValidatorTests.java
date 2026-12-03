package com.collector.notification.config;

import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AudienceValidatorTests {

    private final AudienceValidator validator = new AudienceValidator("collector-api");

    private static Jwt token(List<String> audience) {
        Jwt.Builder builder = Jwt.withTokenValue("t")
                .header("alg", "RS256")
                .subject("utilisateur")
                .issuedAt(Instant.parse("2026-01-01T00:00:00Z"))
                .expiresAt(Instant.parse("2026-01-01T00:05:00Z"));
        if (audience != null) {
            builder.claim("aud", audience);
        }
        return builder.build();
    }

    @Test
    void acceptsATokenForTheApi() {
        assertTrue(validator.validate(token(List.of("collector-api", "account"))).getErrors().isEmpty());
    }

    @Test
    void refusesATokenForAnotherAudience() {
        assertFalse(validator.validate(token(List.of("payment-service"))).getErrors().isEmpty());
    }

    @Test
    void refusesATokenWithoutAudience() {
        assertFalse(validator.validate(token(null)).getErrors().isEmpty());
    }
}
