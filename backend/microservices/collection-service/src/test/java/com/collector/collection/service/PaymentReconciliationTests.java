package com.collector.collection.service;

import com.collector.collection.payment.CardDetails;
import com.collector.collection.payment.FakePaymentGateway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Un paiement débité sans commande (panne entre le débit et la commande, réponse perdue) est remboursé. */
@SpringBootTest
class PaymentReconciliationTests {

    private static final CardDetails CARD = new CardDetails("4242 4242 4242 4242", "Walaa Test", "12/40", "123");

    @Autowired
    private PaymentReconciliationService reconciliation;

    @Autowired
    private FakePaymentGateway payments;

    @BeforeEach
    void setUp() {
        payments.setDown(false);
        payments.charged().clear();
        payments.refunded().clear();
    }

    @Test
    void aPaymentWithoutOrderIsRefunded() {
        String orphan = payments.charge(UUID.randomUUID(), CARD, new BigDecimal("23.00"), UUID.randomUUID()).paymentId();

        int detected = reconciliation.reconcile(Instant.now());

        assertEquals(1, detected);
        assertEquals(java.util.List.of(orphan), payments.refunded());
    }

    @Test
    void nothingToDoWhenThereIsNoPayment() {
        assertEquals(0, reconciliation.reconcile(Instant.now()));
        assertTrue(payments.refunded().isEmpty());
    }

    @Test
    void aRefundedPaymentIsNotRefundedAgainOnTheNextRun() {
        String orphan = payments.charge(UUID.randomUUID(), CARD, BigDecimal.TEN, UUID.randomUUID()).paymentId();

        assertEquals(1, reconciliation.reconcile(Instant.now()));
        assertEquals(0, reconciliation.reconcile(Instant.now()));
        assertEquals(java.util.List.of(orphan), payments.refunded());
    }

    @Test
    void aFailingPaymentServiceDoesNotBreakTheScheduledRun() {
        payments.charge(UUID.randomUUID(), CARD, BigDecimal.TEN, UUID.randomUUID());
        payments.setDown(true);

        // La tâche planifiée avale l'erreur et réessaiera au prochain passage.
        reconciliation.runScheduled();
        assertTrue(payments.refunded().isEmpty());
    }
}
