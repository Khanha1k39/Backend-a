package com.cinema.payment;

import com.cinema.common.event.EventEnvelope;
import com.cinema.common.event.EventJson;
import com.cinema.common.event.Events;
import com.cinema.common.event.Topics;
import com.cinema.payment.infrastructure.security.HmacSigner;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.utility.DockerImageName;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Testcontainers
class PaymentServiceIT {

    private static final String WEBHOOK_SECRET = "test-webhook-secret";

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("payment_db")
            .withUsername("payment")
            .withPassword("payment");

    @Container
    static KafkaContainer kafka = new KafkaContainer(DockerImageName.parse("apache/kafka:3.8.1"));

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        registry.add("spring.kafka.bootstrap-servers", kafka::getBootstrapServers);
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;

    @Autowired
    private EventJson eventJson;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private HmacSigner hmacSigner;

    @Test
    void fullFlowBookingCreatedCheckoutIdempotencyWebhookAndPaymentSucceededEvent() throws Exception {
        UUID bookingId = UUID.randomUUID();
        String userId = "user-it-1";

        // 1. Publish BookingCreated on booking.events
        Events.BookingCreated created = new Events.BookingCreated(
                bookingId,
                userId,
                "user1@cinema.local",
                "user1",
                10L,
                "Dune: Part Two",
                "CGV Vincom",
                "Hall 1",
                Instant.now().plusSeconds(3600),
                List.of(new Events.SeatLine("A5", "STANDARD", new BigDecimal("90000"))),
                new BigDecimal("90000"),
                "VND",
                Instant.now().plusSeconds(600));
        EventEnvelope createdEnvelope = eventJson.envelope(
                Topics.EventTypes.BOOKING_CREATED, bookingId.toString(), created);
        kafkaTemplate.send(Topics.BOOKING_EVENTS, bookingId.toString(), eventJson.write(createdEnvelope)).get();

        // Wait for consumer to create PENDING payment
        awaitUntil(() -> {
            MvcResult res = mockMvc.perform(get("/api/payments/booking/{id}", bookingId)
                            .with(jwt().jwt(j -> j.subject(userId))))
                    .andReturn();
            return res.getResponse().getStatus() == 200
                    && res.getResponse().getContentAsString().contains("\"PENDING\"");
        }, Duration.ofSeconds(15));

        // 2. Checkout with Idempotency-Key -> 202 PROCESSING
        String checkoutBody = """
                {"method":"MOCK_CARD","simulate":"SUCCESS"}
                """;
        MvcResult firstCheckout = mockMvc.perform(post("/api/payments/booking/{id}/checkout", bookingId)
                        .with(jwt().jwt(j -> j.subject(userId)))
                        .header("Idempotency-Key", "idem-key-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(checkoutBody))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("PROCESSING"))
                .andExpect(jsonPath("$.transactionRef").isNotEmpty())
                .andReturn();

        JsonNode firstJson = objectMapper.readTree(firstCheckout.getResponse().getContentAsString());
        String transactionRef = firstJson.get("transactionRef").asText();

        // 3. Idempotent replay (same key + same body) -> exact same response
        mockMvc.perform(post("/api/payments/booking/{id}/checkout", bookingId)
                        .with(jwt().jwt(j -> j.subject(userId)))
                        .header("Idempotency-Key", "idem-key-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(checkoutBody))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.transactionRef").value(transactionRef))
                .andExpect(jsonPath("$.status").value("PROCESSING"));

        // 4. Same key + different body -> 422 IDEMPOTENCY_KEY_REUSED
        mockMvc.perform(post("/api/payments/booking/{id}/checkout", bookingId)
                        .with(jwt().jwt(j -> j.subject(userId)))
                        .header("Idempotency-Key", "idem-key-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"method":"MOCK_CARD","simulate":"FAIL"}
                                """))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED"));

        // 5. Invalid HMAC signature on webhook -> 401
        String webhookPayload = objectMapper.writeValueAsString(Map.of(
                "transactionRef", transactionRef,
                "bookingId", bookingId.toString(),
                "status", "SUCCESS"));
        mockMvc.perform(post("/api/payments/webhook")
                        .header("X-Signature", "invalid-signature")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(webhookPayload))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_SIGNATURE"));

        // 6. Valid signed webhook (public, no JWT) -> 200, payment SUCCEEDED, PaymentSucceeded published
        String validSig = hmacSigner.sign(webhookPayload, WEBHOOK_SECRET);
        mockMvc.perform(post("/api/payments/webhook")
                        .header("X-Signature", validSig)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(webhookPayload))
                .andExpect(status().isOk());

        // Duplicate webhook delivery is ignored idempotently
        mockMvc.perform(post("/api/payments/webhook")
                        .header("X-Signature", validSig)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(webhookPayload))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/payments/booking/{id}", bookingId)
                        .with(jwt().jwt(j -> j.subject(userId))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCEEDED"));

        // Verify PaymentSucceeded event on payment.events
        EventEnvelope published = pollForEvent(Topics.PAYMENT_EVENTS, bookingId.toString(),
                Topics.EventTypes.PAYMENT_SUCCEEDED, Duration.ofSeconds(15));
        assertThat(published).isNotNull();
        Events.PaymentSucceeded succeededPayload = eventJson.payload(published, Events.PaymentSucceeded.class);
        assertThat(succeededPayload.bookingId()).isEqualTo(bookingId);
        assertThat(succeededPayload.transactionRef()).isEqualTo(transactionRef);
    }

    private EventEnvelope pollForEvent(String topic, String aggregateId, String eventType, Duration timeout) {
        Properties props = new Properties();
        props.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers());
        props.put(ConsumerConfig.GROUP_ID_CONFIG, "payment-it-" + UUID.randomUUID());
        props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        props.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());
        props.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());

        long deadline = System.currentTimeMillis() + timeout.toMillis();
        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(props)) {
            consumer.subscribe(List.of(topic));
            while (System.currentTimeMillis() < deadline) {
                ConsumerRecords<String, String> records = consumer.poll(Duration.ofMillis(250));
                for (ConsumerRecord<String, String> rec : records) {
                    EventEnvelope env = eventJson.read(rec.value());
                    if (aggregateId.equals(env.aggregateId()) && eventType.equals(env.eventType())) {
                        return env;
                    }
                }
            }
        }
        return null;
    }

    private void awaitUntil(ThrowingBooleanSupplier condition, Duration timeout) throws Exception {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        while (System.currentTimeMillis() < deadline) {
            if (condition.getAsBoolean()) {
                return;
            }
            Thread.sleep(200);
        }
        throw new AssertionError("Condition not met within " + timeout);
    }

    @FunctionalInterface
    private interface ThrowingBooleanSupplier {
        boolean getAsBoolean() throws Exception;
    }
}
