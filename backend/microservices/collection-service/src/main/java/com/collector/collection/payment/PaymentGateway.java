package com.collector.collection.payment;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Le prestataire de paiement, vu du site. Le service des commandes ne connaît que ce contrat :
 * le paiement est fait par un autre service (payment-service), joint en HTTP par {@link RemotePaymentGateway}.
 */
public interface PaymentGateway {

    /**
     * Prélève le montant sur la carte de l'acheteur (payerId). La clé d'idempotence identifie cette tentative d'achat :
     * si la réponse se perd et que l'appel est rejoué avec la même clé, le service de paiement ne débite pas deux fois.
     *
     * @throws PaymentDeclinedException si le paiement est refusé
     * @throws PaymentUnavailableException si le service de paiement ne répond pas correctement
     */
    PaymentReceipt charge(UUID payerId, CardDetails card, BigDecimal amount, UUID idempotencyKey);

    /**
     * Rembourse un paiement accepté (compensation d'un achat qui n'a pas pu aboutir).
     *
     * @throws PaymentUnavailableException si le remboursement n'a pas pu être demandé
     */
    void refund(String paymentId);

    /**
     * Identifiants des paiements acceptés (non remboursés) créés avant la date donnée, pour les rapprocher des commandes.
     *
     * @throws PaymentUnavailableException si la liste n'a pas pu être obtenue
     */
    List<String> succeededBefore(Instant before);
}
