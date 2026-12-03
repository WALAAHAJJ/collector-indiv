package com.collector.collection.payment;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Le jeton de service, face à un faux Keycloak. */
class KeycloakServiceTokenProviderTests {

    private HttpServer server;
    private final AtomicInteger calls = new AtomicInteger();
    private final AtomicReference<String> lastForm = new AtomicReference<>();
    private volatile int status = 200;
    private volatile String body = "{\"access_token\":\"jeton-1\",\"expires_in\":300}";

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/token", exchange -> {
            calls.incrementAndGet();
            lastForm.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    private KeycloakServiceTokenProvider provider() {
        return new KeycloakServiceTokenProvider(
                "http://127.0.0.1:" + server.getAddress().getPort() + "/token", "collection-service", "secret-de-test");
    }

    @Test
    void asksForAClientCredentialsTokenAndKeepsItUntilItExpires() {
        KeycloakServiceTokenProvider provider = provider();

        assertEquals("jeton-1", provider.token());
        assertEquals("jeton-1", provider.token());

        assertEquals(1, calls.get());
        assertTrue(lastForm.get().contains("grant_type=client_credentials"));
        assertTrue(lastForm.get().contains("client_id=collection-service"));
        assertTrue(lastForm.get().contains("client_secret=secret-de-test"));
    }

    @Test
    void aTokenAboutToExpireIsRequestedAgain() {
        body = "{\"access_token\":\"jeton-court\",\"expires_in\":10}";
        KeycloakServiceTokenProvider provider = provider();

        provider.token();
        provider.token();

        assertEquals(2, calls.get());
    }

    @Test
    void aRefusalByKeycloakMeansUnavailable() {
        status = 401;
        body = "{\"error\":\"unauthorized_client\"}";

        assertThrows(PaymentUnavailableException.class, () -> provider().token());
    }

    @Test
    void aReplyWithoutTokenMeansUnavailable() {
        body = "{}";

        assertThrows(PaymentUnavailableException.class, () -> provider().token());
    }
}
