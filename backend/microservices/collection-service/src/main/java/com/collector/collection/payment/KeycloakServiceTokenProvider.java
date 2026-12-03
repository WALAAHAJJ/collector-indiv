package com.collector.collection.payment;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;

/**
 * Obtient auprès de Keycloak un jeton de service (flux « client credentials ») : collection-service s'authentifie
 * avec son identifiant et son secret, Keycloak lui délivre un jeton court destiné à payment-service.
 * Le jeton est gardé jusqu'à peu avant son expiration pour ne pas interroger Keycloak à chaque paiement.
 */
@Component
public class KeycloakServiceTokenProvider implements ServiceTokenProvider {

    private static final ParameterizedTypeReference<Map<String, Object>> JSON_OBJECT = new ParameterizedTypeReference<>() {
    };
    private static final Duration MARGIN = Duration.ofSeconds(30);

    private final RestClient client;
    private final String tokenUri;
    private final String clientId;
    private final String clientSecret;

    private String cached;
    private Instant cachedUntil = Instant.MIN;

    public KeycloakServiceTokenProvider(
            @Value("${app.payment.token-uri}") String tokenUri,
            @Value("${app.payment.client-id}") String clientId,
            @Value("${app.payment.client-secret:}") String clientSecret
    ) {
        this.client = RestClient.create();
        this.tokenUri = tokenUri;
        this.clientId = clientId;
        this.clientSecret = clientSecret;
    }

    @Override
    public synchronized String token() {
        Instant now = Instant.now();
        if (cached != null && now.isBefore(cachedUntil)) {
            return cached;
        }

        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "client_credentials");
        form.add("client_id", clientId);
        form.add("client_secret", clientSecret);

        Map<String, Object> reply;
        try {
            reply = client.post().uri(tokenUri)
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(form)
                    .retrieve()
                    .body(JSON_OBJECT);
        } catch (RestClientException exception) {
            throw new PaymentUnavailableException("Jeton de service refusé ou Keycloak injoignable.", exception);
        }

        Object accessToken = reply == null ? null : reply.get("access_token");
        if (!(accessToken instanceof String value) || value.isBlank()) {
            throw new PaymentUnavailableException("Keycloak n'a pas renvoyé de jeton de service.");
        }

        long seconds = reply.get("expires_in") instanceof Number number ? number.longValue() : 0;
        cached = value;
        cachedUntil = now.plusSeconds(seconds).minus(MARGIN);
        return cached;
    }
}
