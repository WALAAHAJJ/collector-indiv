package com.collector.payment.api;

import com.collector.payment.domain.Payment;
import com.collector.payment.domain.PaymentStatus;
import com.collector.payment.repository.PaymentRepository;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class PaymentApiTests {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private PaymentRepository repository;

    private final UUID alice = UUID.randomUUID();

    @BeforeEach
    void cleanDatabase() {
        repository.deleteAll();
    }

    /** Le jeton de service de collection-service : son sujet est le compte de service, pas un acheteur. */
    private RequestPostProcessor asService() {
        return jwt().jwt(token -> token.subject(UUID.randomUUID().toString()).claim("azp", "collection-service"));
    }

    private static String body(String amount, String card, String expiry) {
        return """
                {"amount": %s, "cardNumber": "%s", "cardHolder": "Walaa Test", "expiry": "%s", "cvc": "123"}
                """.formatted(amount, card, expiry);
    }

    /** collection-service indique le payeur et la clé d'idempotence dans la demande : on les ajoute au corps. */
    private ResultActions charge(UUID payer, String body) throws Exception {
        return charge(payer, body, UUID.randomUUID());
    }

    private ResultActions charge(UUID payer, String body, UUID key) throws Exception {
        String extra = "\"payerId\": \"" + payer + "\", \"idempotencyKey\": \"" + key + "\"";
        String withExtra = body.trim().equals("{}")
                ? "{" + extra + "}"
                : body.replaceFirst("\\{", "{" + extra + ", ");

        return mockMvc.perform(post("/api/payments").with(asService())
                .contentType(MediaType.APPLICATION_JSON).content(withExtra));
    }

    private UUID acceptedPaymentOf(UUID user) throws Exception {
        String json = charge(user, body("23.00", "4242 4242 4242 4242", "12/40"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();

        return UUID.fromString(JsonPath.read(json, "$.id"));
    }

    @Test
    void rejectsRequestsWithoutToken() throws Exception {
        mockMvc.perform(post("/api/payments").contentType(MediaType.APPLICATION_JSON)
                        .content(body("23.00", "4242424242424242", "12/40")))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/payments/" + UUID.randomUUID())).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/payments/" + UUID.randomUUID() + "/refund")).andExpect(status().isUnauthorized());
    }

    @Test
    void rejectsARequestWithoutPayer() throws Exception {
        mockMvc.perform(post("/api/payments").with(asService())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("23.00", "4242424242424242", "12/40")))
                .andExpect(status().isBadRequest());

        assertEquals(0, repository.count());
    }

    @Test
    void rejectsARequestWithoutIdempotencyKey() throws Exception {
        mockMvc.perform(post("/api/payments").with(asService())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(("{\"payerId\": \"" + alice + "\", ")
                                + body("23.00", "4242424242424242", "12/40").trim().substring(1)))
                .andExpect(status().isBadRequest());

        assertEquals(0, repository.count());
    }

    @Test
    void replayingARequestDoesNotChargeTwice() throws Exception {
        UUID key = UUID.randomUUID();
        String first = charge(alice, body("23.00", "4242 4242 4242 4242", "12/40"), key)
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String second = charge(alice, body("23.00", "4242 4242 4242 4242", "12/40"), key)
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();

        assertEquals((String) JsonPath.read(first, "$.id"), JsonPath.read(second, "$.id"));
        assertEquals(1, repository.count());
    }

    @Test
    void replayingADeclinedRequestIsDeclinedAgainWithoutNewTrace() throws Exception {
        UUID key = UUID.randomUUID();
        charge(alice, body("23.00", "4000 0000 0000 0002", "12/40"), key).andExpect(status().isPaymentRequired());
        charge(alice, body("23.00", "4000 0000 0000 0002", "12/40"), key).andExpect(status().isPaymentRequired());

        assertEquals(1, repository.count());
    }

    @Test
    void aKeyReusedForAnotherAmountOrPayerIsRefused() throws Exception {
        UUID key = UUID.randomUUID();
        charge(alice, body("23.00", "4242 4242 4242 4242", "12/40"), key).andExpect(status().isCreated());

        charge(alice, body("99.00", "4242 4242 4242 4242", "12/40"), key).andExpect(status().isConflict());
        charge(UUID.randomUUID(), body("23.00", "4242 4242 4242 4242", "12/40"), key).andExpect(status().isConflict());
        assertEquals(1, repository.count());
    }

    @Test
    void listsAcceptedPaymentsBeforeADate() throws Exception {
        UUID accepted = acceptedPaymentOf(alice);
        UUID refunded = acceptedPaymentOf(alice);
        mockMvc.perform(post("/api/payments/" + refunded + "/refund").with(asService())).andExpect(status().isOk());
        charge(alice, body("23.00", "4000 0000 0000 0002", "12/40")).andExpect(status().isPaymentRequired());

        mockMvc.perform(get("/api/payments").param("succeededBefore", "2999-01-01T00:00:00Z").with(asService()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(accepted.toString()));
        mockMvc.perform(get("/api/payments").param("succeededBefore", "2000-01-01T00:00:00Z").with(asService()))
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void acceptsTheTestCardAndKeepsOnlyTheEndOfTheNumber() throws Exception {
        charge(alice, body("23.00", "4242 4242 4242 4242", "12/40"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("SUCCEEDED"))
                .andExpect(jsonPath("$.amount").value(23.00))
                .andExpect(jsonPath("$.last4").value("4242"))
                .andExpect(jsonPath("$.id").exists())
                .andExpect(content().string(not(containsString("4242 4242"))));

        List<Payment> saved = repository.findAll();
        assertEquals(1, saved.size());
        assertEquals(alice, saved.get(0).getUserId());
        assertEquals(PaymentStatus.SUCCEEDED, saved.get(0).getStatus());
    }

    @Test
    void refusesTheDeclinedTestCardButKeepsATrace() throws Exception {
        charge(alice, body("23.00", "4000 0000 0000 0002", "12/40"))
                .andExpect(status().isPaymentRequired());

        List<Payment> saved = repository.findAll();
        assertEquals(1, saved.size());
        assertEquals(PaymentStatus.DECLINED, saved.get(0).getStatus());
        assertEquals("Paiement refusé par la banque.", saved.get(0).getDeclineReason());
    }

    @Test
    void refusesAnInvalidOrExpiredCard() throws Exception {
        charge(alice, body("23.00", "4242 4242 4242 4241", "12/40")).andExpect(status().isPaymentRequired());
        charge(alice, body("23.00", "4242 4242 4242 4242", "01/20")).andExpect(status().isPaymentRequired());
    }

    @Test
    void rejectsMalformedRequests() throws Exception {
        charge(alice, body("0", "4242424242424242", "12/40")).andExpect(status().isBadRequest());
        charge(alice, body("-5.00", "4242424242424242", "12/40")).andExpect(status().isBadRequest());
        charge(alice, body("23.00", "abcd", "12/40")).andExpect(status().isBadRequest());
        charge(alice, body("23.00", "4242424242424242", "13/40")).andExpect(status().isBadRequest());
        charge(alice, "{}").andExpect(status().isBadRequest());

        assertEquals(0, repository.count());
    }

    @Test
    void aPaymentCanBeReadById() throws Exception {
        UUID id = acceptedPaymentOf(alice);

        mockMvc.perform(get("/api/payments/" + id).with(asService()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id.toString()))
                .andExpect(jsonPath("$.status").value("SUCCEEDED"));
    }

    @Test
    void anAcceptedPaymentCanBeRefundedOnlyOnce() throws Exception {
        UUID id = acceptedPaymentOf(alice);

        mockMvc.perform(post("/api/payments/" + id + "/refund").with(asService()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REFUNDED"))
                .andExpect(jsonPath("$.refundedAt").exists());

        mockMvc.perform(post("/api/payments/" + id + "/refund").with(asService()))
                .andExpect(status().isConflict());
    }

    @Test
    void aDeclinedPaymentCannotBeRefunded() throws Exception {
        Payment declined = repository.save(Payment.declined(
                alice, new BigDecimal("10.00"), "0002", "refus", Instant.parse("2026-06-15T10:00:00Z")));

        mockMvc.perform(post("/api/payments/" + declined.getId() + "/refund").with(asService()))
                .andExpect(status().isConflict());
    }

    @Test
    void anUnknownPaymentIsNotFound() throws Exception {
        mockMvc.perform(get("/api/payments/" + UUID.randomUUID()).with(asService()))
                .andExpect(status().isNotFound());
    }
}
