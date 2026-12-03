package com.collector.payment.config;

import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;

import java.util.List;

/**
 * N'accepte que les jetons destinés à ce service (champ aud) et délivrés au service autorisé à l'appeler
 * (champ azp, le « client » Keycloak qui a demandé le jeton). Un jeton d'utilisateur, même valide pour le site,
 * est donc refusé ici : seul collection-service peut déclencher un paiement.
 */
public class ServiceCallerValidator implements OAuth2TokenValidator<Jwt> {

    private static final OAuth2Error REFUSED = new OAuth2Error(
            "invalid_token", "Jeton non destiné à payment-service ou délivré à un autre appelant.", null);

    private final String audience;
    private final String allowedClient;

    public ServiceCallerValidator(String audience, String allowedClient) {
        this.audience = audience;
        this.allowedClient = allowedClient;
    }

    @Override
    public OAuth2TokenValidatorResult validate(Jwt token) {
        List<String> audiences = token.getAudience();
        boolean rightAudience = audiences != null && audiences.contains(audience);
        boolean rightCaller = allowedClient.equals(token.getClaimAsString("azp"));

        return rightAudience && rightCaller
                ? OAuth2TokenValidatorResult.success()
                : OAuth2TokenValidatorResult.failure(REFUSED);
    }
}
