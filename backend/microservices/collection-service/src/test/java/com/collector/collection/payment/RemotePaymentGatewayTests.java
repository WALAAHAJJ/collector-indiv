package com.collector.collection.payment;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Le client HTTP du service de paiement, face à un faux serveur qui répond ce qu'on lui demande. */
class RemotePaymentGatewayTests {

    private static final CardDetails CARD = new CardDetails("4242 4242 4242 4242", "Walaa Test", "12/40", "123");

    private static final UUID PAYER = UUID.randomUUID();
    private static final UUID KEY = UUID.randomUUID();

    private HttpServer server;
    private final AtomicReference<String> lastRequest = new AtomicReference<>();
    private final AtomicReference<String> lastAuthorization = new AtomicReference<>();
    private final AtomicInteger calls = new AtomicInteger();
    private volatile boolean dropFirstCall = false;
    private volatile int status = 201;
    private volatile String body = "";
    private RemotePaymentGateway gateway;

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            String payload = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            if (calls.incrementAndGet() == 1 && dropFirstCall) {
                exchange.close();
                return;
            }
            lastAuthorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            lastRequest.set(exchange.getRequestMethod() + " " + exchange.getRequestURI().getPath() + " " + payload);
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
            if (bytes.length > 0) {
                exchange.getResponseBody().write(bytes);
            }
            exchange.close();
        });
        server.start();
        gateway = new RemotePaymentGateway("http://127.0.0.1:" + server.getAddress().getPort(), Duration.ofSeconds(2), () -> "jeton-de-service");
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    @Test
    void anAcceptedPaymentReturnsItsId() {
        String id = UUID.randomUUID().toString();
        body = "{\"id\":\"" + id + "\",\"status\":\"SUCCEEDED\"}";

        PaymentReceipt receipt = gateway.charge(PAYER, CARD, new BigDecimal("23.00"), KEY);

        assertEquals(id, receipt.paymentId());
        assertTrue(lastRequest.get().startsWith("POST /api/payments "));
        assertTrue(lastRequest.get().contains("\"amount\":23.00"));
        assertTrue(lastRequest.get().contains("\"payerId\":\"" + PAYER + "\""));
        assertEquals("Bearer jeton-de-service", lastAuthorization.get());
    }

    @Test
    void theIdempotencyKeyIsSentWithTheRequest() {
        body = "{\"id\":\"" + UUID.randomUUID() + "\"}";

        gateway.charge(PAYER, CARD, new BigDecimal("23.00"), KEY);

        assertTrue(lastRequest.get().contains("\"idempotencyKey\":\"" + KEY + "\""));
    }

    @Test
    void aLostResponseIsRetriedOnceWithTheSameKey() {
        String id = UUID.randomUUID().toString();
        body = "{\"id\":\"" + id + "\"}";
        dropFirstCall = true;

        PaymentReceipt receipt = gateway.charge(PAYER, CARD, new BigDecimal("23.00"), KEY);

        assertEquals(id, receipt.paymentId());
        assertEquals(2, calls.get());
        assertTrue(lastRequest.get().contains("\"idempotencyKey\":\"" + KEY + "\""));
    }

    @Test
    void anErrorReplyIsNotRetried() {
        status = 500;
        body = "{}";

        assertThrows(PaymentUnavailableException.class, () -> gateway.charge(PAYER, CARD, BigDecimal.TEN, KEY));

        assertEquals(1, calls.get());
    }

    @Test
    void succeededPaymentsAreListedByIdWithTheDateAsParameter() {
        String first = UUID.randomUUID().toString();
        String second = UUID.randomUUID().toString();
        status = 200;
        body = "[{\"id\":\"" + first + "\",\"status\":\"SUCCEEDED\"},{\"id\":\"" + second + "\",\"status\":\"SUCCEEDED\"}]";

        List<String> ids = gateway.succeededBefore(Instant.parse("2026-12-03T10:00:00Z"));

        assertEquals(List.of(first, second), ids);
        assertTrue(lastRequest.get().startsWith("GET /api/payments "));
        assertEquals("Bearer jeton-de-service", lastAuthorization.get());
    }

    @Test
    void aFailureWhileListingMeansUnavailable() {
        server.stop(0);

        assertThrows(PaymentUnavailableException.class, () -> gateway.succeededBefore(Instant.now()));
    }

    @Test
    void aRefundAlsoUsesTheServiceToken() {
        status = 200;
        body = "{\"status\":\"REFUNDED\"}";

        gateway.refund(UUID.randomUUID().toString());

        assertEquals("Bearer jeton-de-service", lastAuthorization.get());
    }

    @Test
    void noTokenMeansUnavailableAndNoCallIsMade() {
        RemotePaymentGateway withoutToken = new RemotePaymentGateway(
                "http://127.0.0.1:" + server.getAddress().getPort(), Duration.ofSeconds(2),
                () -> {
                    throw new PaymentUnavailableException("pas de jeton");
                });

        assertThrows(PaymentUnavailableException.class, () -> withoutToken.charge(PAYER, CARD, BigDecimal.TEN, KEY));
        assertEquals(null, lastRequest.get());
    }

    @Test
    void aDeclinedPaymentKeepsTheBankMessage() {
        status = 402;
        body = "{\"detail\":\"Paiement refusé par la banque.\"}";

        PaymentDeclinedException exception =
                assertThrows(PaymentDeclinedException.class, () -> gateway.charge(PAYER, CARD, BigDecimal.TEN, KEY));

        assertEquals("Paiement refusé par la banque.", exception.getMessage());
    }

    @Test
    void aServerErrorMeansUnavailable() {
        status = 500;
        body = "<html>oups</html>";

        assertThrows(PaymentUnavailableException.class, () -> gateway.charge(PAYER, CARD, BigDecimal.TEN, KEY));
    }

    @Test
    void aStoppedServerMeansUnavailable() {
        server.stop(0);

        assertThrows(PaymentUnavailableException.class, () -> gateway.charge(PAYER, CARD, BigDecimal.TEN, KEY));
    }

    @Test
    void aRefundCallsTheRefundRoute() {
        String id = UUID.randomUUID().toString();
        status = 200;
        body = "{\"status\":\"REFUNDED\"}";

        gateway.refund(id);

        assertTrue(lastRequest.get().startsWith("POST /api/payments/" + id + "/refund"));
    }

    @Test
    void aRefusedRefundIsReported() {
        status = 409;
        body = "{\"detail\":\"déjà remboursé\"}";

        assertThrows(PaymentUnavailableException.class, () -> gateway.refund(UUID.randomUUID().toString()));
    }

    @Test
    void anInvalidPaymentIdIsRejectedBeforeAnyCall() {
        assertThrows(PaymentUnavailableException.class, () -> gateway.refund("../../admin"));
        assertEquals(null, lastRequest.get());
    }
}
