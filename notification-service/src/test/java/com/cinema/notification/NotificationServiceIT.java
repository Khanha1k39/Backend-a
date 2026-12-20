package com.cinema.notification;

import com.cinema.common.event.EventEnvelope;
import com.cinema.common.event.EventJson;
import com.cinema.common.event.Events;
import com.cinema.common.event.Topics;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.client.RestClient;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.MongoDBContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.utility.DockerImageName;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Testcontainers
class NotificationServiceIT {

    @Container
    static MongoDBContainer mongo = new MongoDBContainer("mongo:7");

    @Container
    static KafkaContainer kafka = new KafkaContainer(DockerImageName.parse("apache/kafka:3.8.1"));

    @Container
    static GenericContainer<?> mailpit = new GenericContainer<>(DockerImageName.parse("axllent/mailpit:latest"))
            .withExposedPorts(1025, 8025)
            .waitingFor(Wait.forHttp("/api/v1/messages").forPort(8025));

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.data.mongodb.uri", mongo::getReplicaSetUrl);
        registry.add("spring.kafka.bootstrap-servers", kafka::getBootstrapServers);
        registry.add("spring.mail.host", mailpit::getHost);
        registry.add("spring.mail.port", () -> mailpit.getMappedPort(1025));
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;

    @Autowired
    private EventJson eventJson;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void bookingConfirmedEventSendsQrEmailToMailpitAndStoresNotificationIdempotently() throws Exception {
        UUID bookingId = UUID.randomUUID();
        String userId = "notif-user-1";
        String ticketCode = "TKT-IT-202601";

        Events.BookingConfirmed confirmed = new Events.BookingConfirmed(
                bookingId,
                UUID.randomUUID(),
                userId,
                "user1@cinema.local",
                "user1",
                7L,
                "Oppenheimer",
                "CGV Vincom Ba Trieu",
                "Hall 2",
                Instant.parse("2026-07-20T13:00:00Z"),
                List.of(new Events.SeatLine("C4", "STANDARD", new BigDecimal("95000"))),
                new BigDecimal("95000"),
                "VND",
                ticketCode);

        EventEnvelope envelope = eventJson.envelope(
                Topics.EventTypes.BOOKING_CONFIRMED, bookingId.toString(), confirmed);
        String json = eventJson.write(envelope);

        kafkaTemplate.send(Topics.BOOKING_EVENTS, bookingId.toString(), json).get();

        // Wait for notification to appear in GET /api/notifications/me
        awaitUntil(() -> {
            MvcResult res = mockMvc.perform(get("/api/notifications/me")
                            .with(jwt().jwt(j -> j.subject(userId))))
                    .andReturn();
            return res.getResponse().getStatus() == 200
                    && res.getResponse().getContentAsString().contains(ticketCode);
        }, Duration.ofSeconds(20));

        mockMvc.perform(get("/api/notifications/me")
                        .with(jwt().jwt(j -> j.subject(userId))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].type").value("BOOKING_CONFIRMED"))
                .andExpect(jsonPath("$[0].channel").value("EMAIL"))
                .andExpect(jsonPath("$[0].status").value("SENT"));

        // Verify email was received by Mailpit with inline QR code
        String mailpitApi = "http://" + mailpit.getHost() + ":" + mailpit.getMappedPort(8025);
        RestClient client = RestClient.create(mailpitApi);
        String listJson = client.get().uri("/api/v1/messages").retrieve().body(String.class);
        JsonNode listNode = objectMapper.readTree(listJson);
        assertThat(listNode.get("total").asInt()).isEqualTo(1);

        String messageId = listNode.get("messages").get(0).get("ID").asText();
        String msgJson = client.get().uri("/api/v1/message/{id}", messageId).retrieve().body(String.class);
        JsonNode msgNode = objectMapper.readTree(msgJson);

        assertThat(msgNode.get("Subject").asText()).contains("Oppenheimer").contains(ticketCode);
        assertThat(msgNode.get("HTML").asText())
                .contains("Oppenheimer")
                .contains("20/07/2026 at 20:00 (GMT+7)")
                .contains("C4")
                .contains(ticketCode);
        assertThat(msgNode.get("Inline").size()).isGreaterThanOrEqualTo(1);
        assertThat(msgNode.get("Inline").get(0).get("ContentType").asText()).isEqualTo("image/png");

        // Send exact duplicate event -> Mongo inbox guard prevents duplicate email/notification
        kafkaTemplate.send(Topics.BOOKING_EVENTS, bookingId.toString(), json).get();
        Thread.sleep(1500);

        mockMvc.perform(get("/api/notifications/me")
                        .with(jwt().jwt(j -> j.subject(userId))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1));
    }

    private void awaitUntil(ThrowingBooleanSupplier condition, Duration timeout) throws Exception {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        while (System.currentTimeMillis() < deadline) {
            if (condition.getAsBoolean()) {
                return;
            }
            Thread.sleep(250);
        }
        throw new AssertionError("Condition not met within " + timeout);
    }

    @FunctionalInterface
    private interface ThrowingBooleanSupplier {
        boolean getAsBoolean() throws Exception;
    }
}
