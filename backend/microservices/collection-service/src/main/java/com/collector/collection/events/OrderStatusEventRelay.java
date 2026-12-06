package com.collector.collection.events;

import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/** Enregistre l'événement d'étape dans la boîte d'envoi avec la transaction de la commande (même raison que pour les ventes). */
@Component
class OrderStatusEventRelay {

    private final OrderStatusEventPublisher publisher;

    OrderStatusEventRelay(OrderStatusEventPublisher publisher) {
        this.publisher = publisher;
    }

    @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT)
    void onStatusChange(OrderStatusEvent event) {
        publisher.publish(event);
    }
}
