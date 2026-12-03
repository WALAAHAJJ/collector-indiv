package com.collector.payment.config;

import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ServiceCallerValidatorTests {

    private final ServiceCallerValidator validator = new ServiceCallerValidator("payment-service", "collection-service");

    private static Jwt token(Object audience, String authorizedParty) {
        Jwt.Builder builder = Jwt.withTokenValue("t")
                .header("alg", "RS256")
                .subject("compte-de-service")
                .issuedAt(Instant.parse("2026-01-01T00:00:00Z"))
                .expiresAt(Instant.parse("2026-01-01T00:05:00Z"));
        if (audience != null) {
            builder.claim("aud", audience);
        }
        if (authorizedParty != null) {
            builder.claim("azp", authorizedParty);
        }
        return builder.build();
    }

    @Test
    void acceptsTheServiceTokenOfCollectionService() {
        assertTrue(validator.validate(token(List.of("payment-service"), "collection-service")).getErrors().isEmpty());
    }

    @Test
    void refusesAUserTokenOfTheWebsite() {
        assertFalse(validator.validate(token(List.of("account"), "collector-web")).getErrors().isEmpty());
    }

    @Test
    void refusesATokenForAnotherAudience() {
        assertFalse(validator.validate(token(List.of("notification-service"), "collection-service")).getErrors().isEmpty());
    }

    @Test
    void refusesAnotherCallerEvenWithTheRightAudience() {
        assertFalse(validator.validate(token(List.of("payment-service"), "collector-web")).getErrors().isEmpty());
    }

    @Test
    void refusesATokenWithoutAudienceOrCaller() {
        assertFalse(validator.validate(token(null, null)).getErrors().isEmpty());
    }
}
