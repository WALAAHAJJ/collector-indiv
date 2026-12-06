package com.collector.collection.events;

import com.collector.collection.domain.ListingStatus;
import com.collector.collection.domain.OrderStatus;
import com.collector.collection.domain.OutboxEvent;
import com.collector.collection.repository.OutboxEventRepository;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Boîte d'envoi : les événements sont écrits avec la modification, puis envoyés même si RabbitMQ était arrêté.
 *
 * <p>Le pom désactive les événements pendant les tests (app.events.enabled=false) ; ce test les active, car il vérifie
 * justement leur écriture dans la boîte d'envoi. Il ne se connecte jamais à RabbitMQ : la tâche d'envoi est
 * désactivée en test et l'envoi est joué avec un faux RabbitTemplate.
 */
@SpringBootTest(properties = "app.events.enabled=true")
@AutoConfigureMockMvc
class OutboxTests {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private OutboxEventRepository repository;

    @Autowired
    private OutboxEventPublisher publisher;

    @Autowired
    private OutboxRelay realRelay;

    @Autowired
    private Clock clock;

    /** Un RabbitTemplate qui note ce qu'on lui demande d'envoyer, sans réseau, et qui peut simuler une panne. */
    private static final class RecordingTemplate extends RabbitTemplate {

        final List<String> exchanges = new ArrayList<>();
        final List<String> routingKeys = new ArrayList<>();
        final List<Message> messages = new ArrayList<>();
        boolean failing;

        @Override
        public void send(String exchange, String routingKey, Message message) {
            if (failing) {
                throw new AmqpException("RabbitMQ est arrêté");
            }

            exchanges.add(exchange);
            routingKeys.add(routingKey);
            messages.add(message);
        }
    }

    private OutboxRelay relay(RecordingTemplate template, Duration alertAfter) {
        return new OutboxRelay(repository, template, clock, alertAfter, Duration.ofDays(7));
    }

    /** Envoie tout ce qui attend (les autres tests de la même base ont pu laisser des événements). */
    private void drain() {
        OutboxRelay relay = relay(new RecordingTemplate(), Duration.ofMinutes(5));
        while (relay.relayPending() > 0) {
            // on recommence tant que quelque chose part
        }
    }

    /** Un nom d'annonce unique, sans chiffres : la modération refuse les suites de chiffres (numéros de téléphone). */
    private String uniqueName() {
        return "Objet " + UUID.randomUUID().toString().replace("-", "").replaceAll("[0-9]", "g");
    }

    private String createListing(String name) throws Exception {
        String body = """
                {
                  "name": "%s",
                  "category": "Timbres",
                  "description": "En bon état",
                  "price": 25.00,
                  "shippingCost": 3.00,
                  "condition": "GOOD"
                }
                """.formatted(name);

        String response = mockMvc.perform(post("/api/collectibles")
                        .with(jwt().jwt(token -> token.subject(UUID.randomUUID().toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();

        return JsonPath.read(response, "$.id");
    }

    private OutboxEvent rowOf(String body) {
        return repository.findAll().stream()
                .filter(event -> event.getBody().equals(body))
                .findFirst()
                .orElseThrow();
    }

    @Test
    void aListingStatusIsWrittenToTheOutboxWithTheChange() throws Exception {
        drain();
        String name = uniqueName();

        String id = createListing(name);

        List<OutboxEvent> pending = repository.findTop50ByPublishedAtIsNullOrderByCreatedAtAsc();
        assertThat(pending).hasSize(1);
        assertThat(pending.get(0).getBody()).isEqualTo(name);
        assertThat(pending.get(0).getRoutingKey()).isEqualTo("listing.approved");
        assertThat(OutboxMessages.toMessage(pending.get(0)).getMessageProperties().getHeaders())
                .containsEntry("listingId", id);
    }

    @Test
    void theRelaySendsEventsInOrderAndMarksThemPublished() throws Exception {
        drain();
        String first = uniqueName();
        String second = uniqueName();
        createListing(first);
        createListing(second);
        RecordingTemplate template = new RecordingTemplate();

        int sent = relay(template, Duration.ofMinutes(5)).relayPending();

        assertThat(sent).isEqualTo(2);
        assertThat(template.exchanges).containsOnly("collector.events");
        assertThat(template.routingKeys).containsExactly("listing.approved", "listing.approved");
        assertThat(template.messages.stream().map(message -> new String(message.getBody(), StandardCharsets.UTF_8)))
                .containsExactly(first, second);
        assertThat(rowOf(first).getPublishedAt()).isNotNull();
        assertThat(rowOf(second).getPublishedAt()).isNotNull();
        assertThat(repository.countByPublishedAtIsNull()).isZero();
    }

    @Test
    void eventsAreKeptWhileRabbitIsDownAndSentWhenItIsBack() throws Exception {
        drain();
        String name = uniqueName();
        createListing(name);
        RecordingTemplate template = new RecordingTemplate();
        template.failing = true;
        // alertAfter à zéro : l'alerte est journalisée dès la première panne
        OutboxRelay relay = relay(template, Duration.ZERO);

        assertThat(relay.relayPending()).isZero();
        assertThat(relay.relayPending()).isZero();

        OutboxEvent waiting = rowOf(name);
        assertThat(waiting.getPublishedAt()).isNull();
        assertThat(waiting.getAttempts()).isEqualTo(2);
        assertThat(waiting.getLastError()).contains("RabbitMQ est arrêté");

        template.failing = false;

        assertThat(relay.relayPending()).isEqualTo(1);
        OutboxEvent sent = rowOf(name);
        assertThat(sent.getPublishedAt()).isNotNull();
        assertThat(sent.getLastError()).isNull();
        assertThat(template.routingKeys).containsExactly("listing.approved");
    }

    @Test
    void accentsAndTheMessageIdSurviveTheOutbox() {
        String name = uniqueName() + " d'été";
        ListingStatusEvent event = new ListingStatusEvent(
                UUID.randomUUID(), UUID.randomUUID(), name, ListingStatus.REJECTED, "Motif : écrire à l'équipe", Instant.now());

        publisher.publish(event);

        OutboxEvent row = rowOf(name);
        Message restored = OutboxMessages.toMessage(row);
        assertThat(row.getRoutingKey()).isEqualTo("listing.rejected");
        assertThat(new String(restored.getBody(), StandardCharsets.UTF_8)).isEqualTo(name);
        assertThat(restored.getMessageProperties().getMessageId()).isEqualTo(row.getMessageId()).isNotBlank();
        assertThat(restored.getMessageProperties().getHeaders())
                .containsEntry("reason", "Motif : écrire à l'équipe")
                .containsEntry("status", "REJECTED")
                .containsEntry("ownerId", event.ownerId().toString());
    }

    @Test
    void salesAndOrderStepsAreRecordedAndPaymentStepIsSkipped() {
        String name = uniqueName();
        UUID order = UUID.randomUUID();
        long before = repository.count();

        publisher.publish(new SaleEvent(
                order, UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), name, new BigDecimal("22.00"), Instant.now()));
        publisher.publish(new OrderStatusEvent(
                order, UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), name + " expédiée", OrderStatus.SHIPPED, Instant.now()));
        publisher.publish(new OrderStatusEvent(
                order, UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), name + " payée", OrderStatus.PAID, Instant.now()));

        assertThat(repository.count()).isEqualTo(before + 2);
        OutboxEvent sale = rowOf(name);
        assertThat(sale.getRoutingKey()).isEqualTo("order.paid");
        assertThat(OutboxMessages.toMessage(sale).getMessageProperties().getHeaders())
                .containsEntry("orderId", order.toString())
                .containsEntry("sellerNet", "22.00");
        assertThat(rowOf(name + " expédiée").getRoutingKey()).isEqualTo("order.shipped");
    }

    @Test
    void oldPublishedEventsArePurgedAndPendingOnesKept() {
        OutboxEvent old = new OutboxEvent("listing.approved", UUID.randomUUID().toString(), Instant.now(),
                "ancien " + uniqueName(), "", Instant.now());
        old.markPublished(Instant.now().minus(Duration.ofDays(30)));
        repository.save(old);
        OutboxEvent waiting = new OutboxEvent("listing.approved", UUID.randomUUID().toString(), Instant.now(),
                "en attente " + uniqueName(), "", Instant.now());
        repository.save(waiting);

        realRelay.purge();

        assertThat(repository.findById(old.getId())).isEmpty();
        assertThat(repository.findById(waiting.getId())).isPresent();
    }
}
