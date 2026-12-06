package com.collector.collection.events;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Publication des événements par la boîte d'envoi : la méthode écrit le message dans la base, elle ne parle pas à
 * RabbitMQ. Les messages sont construits par les classes Rabbit...Publisher, comme avant ; c'est {@link OutboxRelay}
 * qui les envoie ensuite.
 */
@Component
public class OutboxEventPublisher implements ListingEventPublisher, SaleEventPublisher, OrderStatusEventPublisher {

    private final OutboxRecorder recorder;
    private final boolean enabled;

    public OutboxEventPublisher(OutboxRecorder recorder, @Value("${app.events.enabled:true}") boolean enabled) {
        this.recorder = recorder;
        this.enabled = enabled;
    }

    @Override
    public void publish(ListingStatusEvent event) {
        if (enabled) {
            recorder.record(RabbitListingEventPublisher.routingKey(event), RabbitListingEventPublisher.toMessage(event));
        }
    }

    @Override
    public void publish(SaleEvent event) {
        if (enabled) {
            recorder.record(RabbitSaleEventPublisher.ROUTING_KEY, RabbitSaleEventPublisher.toMessage(event));
        }
    }

    @Override
    public void publish(OrderStatusEvent event) {
        String routingKey = RabbitOrderStatusEventPublisher.routingKeyOf(event.status());

        if (enabled && routingKey != null) {
            recorder.record(routingKey, RabbitOrderStatusEventPublisher.toMessage(event));
        }
    }
}
