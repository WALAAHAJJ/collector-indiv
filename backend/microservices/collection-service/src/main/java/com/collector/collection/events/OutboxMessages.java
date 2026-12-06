package com.collector.collection.events;

import com.collector.collection.domain.OutboxEvent;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;

import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.Map;
import java.util.Properties;

/** Passage d'un message RabbitMQ à une ligne de la boîte d'envoi, et retour. Les en-têtes sont des textes. */
final class OutboxMessages {

    private OutboxMessages() {
    }

    /** Les en-têtes d'un message, écrits au format « propriétés » (les accents sont protégés). */
    static String serializeHeaders(Map<String, Object> headers) {
        Properties properties = new Properties();
        headers.forEach((name, value) -> properties.setProperty(name, String.valueOf(value)));

        StringWriter writer = new StringWriter();
        try {
            properties.store(writer, null);
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
        return writer.toString();
    }

    /** Reconstruit le message tel qu'il aurait été envoyé sans boîte d'envoi (même identifiant, mêmes en-têtes). */
    static Message toMessage(OutboxEvent event) {
        Properties headers = new Properties();
        try {
            headers.load(new StringReader(event.getHeaders()));
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }

        MessageProperties properties = new MessageProperties();
        properties.setMessageId(event.getMessageId());
        properties.setTimestamp(Date.from(event.getOccurredAt()));
        properties.setContentType(MessageProperties.CONTENT_TYPE_TEXT_PLAIN);
        properties.setContentEncoding(StandardCharsets.UTF_8.name());
        properties.setDeliveryMode(MessageDeliveryMode.PERSISTENT);
        headers.stringPropertyNames().forEach(name -> properties.setHeader(name, headers.getProperty(name)));

        return new Message(event.getBody().getBytes(StandardCharsets.UTF_8), properties);
    }
}
