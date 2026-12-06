package com.collector.collection.events;

import com.collector.collection.domain.OutboxEvent;
import com.collector.collection.repository.OutboxEventRepository;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.time.Clock;

/**
 * Écrit un message dans la boîte d'envoi. Appelé pendant la transaction de l'achat ou de la modération :
 * l'événement est enregistré avec elle, ou pas du tout.
 */
@Component
public class OutboxRecorder {

    private final OutboxEventRepository repository;
    private final Clock clock;

    public OutboxRecorder(OutboxEventRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    public void record(String routingKey, Message message) {
        MessageProperties properties = message.getMessageProperties();

        repository.save(new OutboxEvent(
                routingKey,
                properties.getMessageId(),
                properties.getTimestamp().toInstant(),
                new String(message.getBody(), StandardCharsets.UTF_8),
                OutboxMessages.serializeHeaders(properties.getHeaders()),
                clock.instant()
        ));
    }
}
