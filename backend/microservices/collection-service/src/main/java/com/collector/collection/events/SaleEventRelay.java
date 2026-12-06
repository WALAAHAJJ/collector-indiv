package com.collector.collection.events;

import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Enregistre l'événement de vente dans la boîte d'envoi au moment de valider la transaction de l'achat (juste avant
 * le « commit »), avec la commande : les deux sont enregistrés ensemble ou pas du tout.
 *
 * <p>Sans cela, l'événement partirait pendant l'achat : si la base refusait ensuite
 * d'enregistrer la commande, le vendeur serait prévenu d'une vente qui n'a pas eu lieu. Et si RabbitMQ était arrêté
 * au moment du commit, la vente ne serait jamais annoncée : la boîte d'envoi la garde jusqu'à l'envoi.
 */
@Component
class SaleEventRelay {

    private final SaleEventPublisher publisher;

    SaleEventRelay(SaleEventPublisher publisher) {
        this.publisher = publisher;
    }

    @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT)
    void onSale(SaleEvent event) {
        publisher.publish(event);
    }
}
