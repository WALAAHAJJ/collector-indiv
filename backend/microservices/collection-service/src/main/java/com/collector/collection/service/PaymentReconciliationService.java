package com.collector.collection.service;

import com.collector.collection.payment.PaymentGateway;
import com.collector.collection.repository.OrderRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * Détecte les paiements débités sans commande. Le paiement vit dans un autre service : si le service des commandes
 * plante entre le débit et l'enregistrement de la commande, ou perd la réponse du paiement, l'argent est parti sans
 * commande. Cette tâche compare régulièrement les paiements acceptés de payment-service aux commandes
 * et rembourse ceux qui n'ont pas de commande.
 *
 * <p>Seuls les paiements plus anciens que le délai de grâce sont examinés : un achat en cours peut avoir
 * débité la carte sans que sa commande soit encore enregistrée.
 */
@Service
public class PaymentReconciliationService {

    private static final Logger log = LoggerFactory.getLogger(PaymentReconciliationService.class);

    private final PaymentGateway paymentGateway;
    private final OrderRepository orderRepository;
    private final Duration grace;

    public PaymentReconciliationService(
            PaymentGateway paymentGateway,
            OrderRepository orderRepository,
            @Value("${app.reconciliation.grace:PT15M}") Duration grace
    ) {
        this.paymentGateway = paymentGateway;
        this.orderRepository = orderRepository;
        this.grace = grace;
    }

    @Scheduled(
            fixedDelayString = "${app.reconciliation.interval:PT10M}",
            initialDelayString = "${app.reconciliation.initial-delay:PT2M}")
    public void runScheduled() {
        try {
            reconcile(Instant.now().minus(grace));
        } catch (RuntimeException exception) {
            // Le service de paiement peut être arrêté : on réessaiera au prochain passage.
            log.warn("Rapprochement des paiements impossible : {}", exception.getMessage());
        }
    }

    /**
     * Rembourse les paiements acceptés avant {@code before} qui n'ont pas de commande.
     *
     * @return le nombre de paiements sans commande détectés
     */
    public int reconcile(Instant before) {
        List<String> orphans = paymentGateway.succeededBefore(before).stream()
                .filter(paymentId -> !orderRepository.existsByPaymentId(paymentId))
                .toList();

        for (String paymentId : orphans) {
            log.error("Paiement {} débité sans commande : remboursement automatique.", paymentId);
            try {
                paymentGateway.refund(paymentId);
            } catch (RuntimeException exception) {
                log.error("Remboursement impossible pour le paiement {} (nouvel essai au prochain passage).", paymentId, exception);
            }
        }

        return orphans.size();
    }
}
