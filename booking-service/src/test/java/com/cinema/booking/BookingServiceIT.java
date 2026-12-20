package com.cinema.booking;

import com.cinema.booking.api.dto.BookingDto;
import com.cinema.booking.api.dto.CreateBookingRequest;
import com.cinema.booking.api.dto.QueueJoinResponse;
import com.cinema.booking.api.dto.QueueStatusResponse;
import com.cinema.booking.api.dto.SeatMapResponse;
import com.cinema.booking.application.BookingExpiryJob;
import com.cinema.booking.application.BookingService;
import com.cinema.booking.application.QueueAdmitterJob;
import com.cinema.booking.domain.Booking;
import com.cinema.booking.domain.BookingStatus;
import com.cinema.booking.domain.SeatStatus;
import com.cinema.booking.domain.ShowtimeLayout;
import com.cinema.booking.domain.SoldSeat;
import com.cinema.booking.infrastructure.grpc.ShowtimeClient;
import com.cinema.booking.infrastructure.persistence.BookingRepository;
import com.cinema.booking.infrastructure.persistence.SoldSeatRepository;
import com.cinema.booking.infrastructure.redis.SeatHoldStore;
import com.cinema.common.event.EventEnvelope;
import com.cinema.common.event.EventJson;
import com.cinema.common.event.Events;
import com.cinema.common.event.Topics;
import com.cinema.common.web.ApiException;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.utility.DockerImageName;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class BookingServiceIT {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("booking_db")
            .withUsername("booking")
            .withPassword("booking");

    @Container
    static final GenericContainer<?> REDIS = new GenericContainer<>(DockerImageName.parse("redis:7-alpine"))
            .withExposedPorts(6379);

    @Container
    static final KafkaContainer KAFKA = new KafkaContainer(DockerImageName.parse("apache/kafka:3.8.1"));

    @DynamicPropertySource
    static void registerProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
        registry.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
    }

    @MockitoBean
    private ShowtimeClient showtimeClient;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private BookingService bookingService;

    @Autowired
    private BookingExpiryJob bookingExpiryJob;

    @Autowired
    private QueueAdmitterJob queueAdmitterJob;

    @Autowired
    private BookingRepository bookingRepository;

    @Autowired
    private SoldSeatRepository soldSeatRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private StringRedisTemplate redisTemplate;

    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;

    @Autowired
    private EventJson eventJson;

    @BeforeEach
    void configureStubJwtDecoder() {
        when(jwtDecoder.decode(anyString())).thenAnswer(invocation -> {
            String token = invocation.getArgument(0);
            // Format: "<userId>.<role>" (RFC 6750 compliant bearer token chars) e.g. "user1.USER"
            String[] parts = token.split("\\.");
            String userId = parts[0];
            String role = parts.length > 1 ? parts[1] : "USER";
            return Jwt.withTokenValue(token)
                    .header("alg", "none")
                    .subject(userId)
                    .claim("preferred_username", userId)
                    .claim("email", userId + "@cinema.local")
                    .claim("realm_access", Map.of("roles", List.of(role)))
                    .issuedAt(Instant.now().minusSeconds(60))
                    .expiresAt(Instant.now().plusSeconds(3600))
                    .build();
        });
    }

    private ShowtimeLayout showtime(long showtimeId, boolean hot) {
        Instant start = Instant.now().plusSeconds(7200);
        return new ShowtimeLayout(
                showtimeId,
                1L,
                "Interstellar",
                "https://picsum.photos/seed/movie1/400/600",
                1L,
                "CGV Vincom",
                1L,
                "Hall 1",
                start,
                start.plusSeconds(7200),
                new BigDecimal("100000"),
                hot,
                List.of(
                        new ShowtimeLayout.SeatLayout("A1", "A", 1, "STANDARD", new BigDecimal("100000")),
                        new ShowtimeLayout.SeatLayout("A2", "A", 2, "STANDARD", new BigDecimal("100000")),
                        new ShowtimeLayout.SeatLayout("B1", "B", 1, "STANDARD", new BigDecimal("100000")),
                        new ShowtimeLayout.SeatLayout("C1", "C", 1, "STANDARD", new BigDecimal("100000")),
                        new ShowtimeLayout.SeatLayout("D1", "D", 1, "VIP", new BigDecimal("150000"))
                ));
    }

    private HttpHeaders authHeaders(String token, String idempotencyKey) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (idempotencyKey != null) {
            headers.set("Idempotency-Key", idempotencyKey);
        }
        return headers;
    }

    private List<EventEnvelope> pollBookingEvents(KafkaConsumer<String, String> consumer, Duration timeout) {
        List<EventEnvelope> collected = new ArrayList<>();
        long deadline = System.nanoTime() + timeout.toNanos();
        while (System.nanoTime() < deadline) {
            ConsumerRecords<String, String> records = consumer.poll(Duration.ofMillis(200));
            for (ConsumerRecord<String, String> record : records) {
                collected.add(eventJson.read(record.value()));
            }
            if (!collected.isEmpty()) {
                break;
            }
        }
        return collected;
    }

    private KafkaConsumer<String, String> newBookingEventsConsumer() {
        Properties props = new Properties();
        props.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers());
        props.put(ConsumerConfig.GROUP_ID_CONFIG, "it-verifier-" + UUID.randomUUID());
        props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        props.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());
        props.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());
        KafkaConsumer<String, String> consumer = new KafkaConsumer<>(props);
        consumer.subscribe(List.of(Topics.BOOKING_EVENTS));
        return consumer;
    }

    @Test
    void concurrencyTest_50ThreadsCompetingForSameSeat_exactlyOneSucceeds() throws Exception {
        long showtimeId = 1001L;
        when(showtimeClient.getShowtime(showtimeId)).thenReturn(showtime(showtimeId, false));

        int threads = 50;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger successes = new AtomicInteger();
        AtomicInteger conflicts = new AtomicInteger();
        List<Future<?>> futures = new ArrayList<>();

        for (int i = 0; i < threads; i++) {
            final int idx = i;
            futures.add(pool.submit(() -> {
                ready.countDown();
                try {
                    start.await(10, TimeUnit.SECONDS);
                    bookingService.createBooking(
                            new CreateBookingRequest(showtimeId, List.of("A1")),
                            "conc-key-" + idx,
                            null,
                            "user-" + idx,
                            "user" + idx + "@cinema.local",
                            "user" + idx);
                    successes.incrementAndGet();
                } catch (ApiException ex) {
                    if (ex.getStatus() == HttpStatus.CONFLICT && "SEATS_UNAVAILABLE".equals(ex.getCode())) {
                        conflicts.incrementAndGet();
                    } else {
                        throw ex;
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }));
        }

        assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
        start.countDown();
        for (Future<?> f : futures) {
            f.get(30, TimeUnit.SECONDS);
        }
        pool.shutdown();

        assertThat(successes.get()).isEqualTo(1);
        assertThat(conflicts.get()).isEqualTo(threads - 1);

        Integer dbBookings = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM booking WHERE showtime_id = ?", Integer.class, showtimeId);
        assertThat(dbBookings).isEqualTo(1);
    }

    @Test
    void fullSaga_createBookingThenPaymentSucceeded_confirmsAndPublishesBookingConfirmed() throws Exception {
        long showtimeId = 1002L;
        when(showtimeClient.getShowtime(showtimeId)).thenReturn(showtime(showtimeId, false));

        ResponseEntity<BookingDto> createResp = restTemplate.exchange(
                "/api/bookings",
                HttpMethod.POST,
                new HttpEntity<>(new CreateBookingRequest(showtimeId, List.of("A1", "D1")),
                        authHeaders("user1.USER", "saga-key-1")),
                BookingDto.class);

        assertThat(createResp.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        BookingDto created = createResp.getBody();
        assertThat(created).isNotNull();
        assertThat(created.status()).isEqualTo(BookingStatus.PENDING);
        assertThat(created.totalAmount()).isEqualByComparingTo("250000");

        // Publish PaymentSucceeded to payment.events
        UUID paymentId = UUID.randomUUID();
        EventEnvelope paymentEnvelope = eventJson.envelope(
                Topics.EventTypes.PAYMENT_SUCCEEDED,
                created.id().toString(),
                new Events.PaymentSucceeded(
                        created.id(), paymentId, created.totalAmount(), "VND", "MOCK_CARD", "TX-001"));
        kafkaTemplate.send(Topics.PAYMENT_EVENTS, created.id().toString(), eventJson.write(paymentEnvelope))
                .get(10, TimeUnit.SECONDS);

        // Wait until booking is CONFIRMED
        await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> {
            Booking b = bookingRepository.findWithSeatsById(created.id()).orElseThrow();
            assertThat(b.getStatus()).isEqualTo(BookingStatus.CONFIRMED);
            assertThat(b.getTicketCode()).isNotBlank();
            assertThat(b.getPaymentId()).isEqualTo(paymentId);
        });

        // Verify sold_seat in DB + Redis sold set + public seat map shows SOLD
        assertThat(soldSeatRepository.findSeatCodesByShowtimeId(showtimeId))
                .containsExactlyInAnyOrder("A1", "D1");
        assertThat(redisTemplate.opsForSet().members(SeatHoldStore.soldKey(showtimeId)))
                .contains("A1", "D1");
        assertThat(redisTemplate.hasKey(SeatHoldStore.holdKey(showtimeId, "A1"))).isFalse();

        ResponseEntity<SeatMapResponse> seatMapResp = restTemplate.getForEntity(
                "/api/bookings/showtimes/" + showtimeId + "/seats", SeatMapResponse.class);
        assertThat(seatMapResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(seatMapResp.getBody()).isNotNull();
        assertThat(seatMapResp.getBody().seats().stream()
                .filter(s -> s.code().equals("A1") || s.code().equals("D1"))
                .allMatch(s -> s.status() == SeatStatus.SOLD)).isTrue();

        // Verify BookingConfirmed appears on booking.events Kafka topic
        try (KafkaConsumer<String, String> consumer = newBookingEventsConsumer()) {
            List<EventEnvelope> seen = new ArrayList<>();
            await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> {
                seen.addAll(pollBookingEvents(consumer, Duration.ofMillis(500)));
                assertThat(seen).anySatisfy(env -> {
                    assertThat(env.eventType()).isEqualTo(Topics.EventTypes.BOOKING_CONFIRMED);
                    assertThat(env.aggregateId()).isEqualTo(created.id().toString());
                });
            });
        }

        // Duplicate PaymentSucceeded with same eventId must be ignored by InboxGuard
        kafkaTemplate.send(Topics.PAYMENT_EVENTS, created.id().toString(), eventJson.write(paymentEnvelope))
                .get(10, TimeUnit.SECONDS);

        // Staff check-in by ticketCode
        String ticketCode = bookingRepository.findWithSeatsById(created.id()).orElseThrow().getTicketCode();
        ResponseEntity<BookingDto> checkInResp = restTemplate.exchange(
                "/api/bookings/tickets/" + ticketCode + "/check-in",
                HttpMethod.POST,
                new HttpEntity<>(authHeaders("staff1.STAFF", null)),
                BookingDto.class);
        assertThat(checkInResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(checkInResp.getBody().status()).isEqualTo(BookingStatus.CHECKED_IN);
    }

    @Test
    void expiryReleasesSeatsAndLatePaymentTriggersRefundRequested() throws Exception {
        long showtimeId = 1003L;
        when(showtimeClient.getShowtime(showtimeId)).thenReturn(showtime(showtimeId, false));

        BookingDto created = bookingService.createBooking(
                new CreateBookingRequest(showtimeId, List.of("B1")),
                "expiry-key-1", null, "user2", "user2@cinema.local", "user2");

        assertThat(redisTemplate.hasKey(SeatHoldStore.holdKey(showtimeId, "B1"))).isTrue();

        // Force expires_at into the past and run expiry job
        jdbcTemplate.update(
                "UPDATE booking SET expires_at = now() - interval '15 seconds' WHERE id = ?",
                created.id());

        int expiredCount = bookingExpiryJob.expireDueBookings();
        assertThat(expiredCount).isGreaterThanOrEqualTo(1);

        Booking expired = bookingRepository.findWithSeatsById(created.id()).orElseThrow();
        assertThat(expired.getStatus()).isEqualTo(BookingStatus.EXPIRED);
        assertThat(redisTemplate.hasKey(SeatHoldStore.holdKey(showtimeId, "B1"))).isFalse();

        SeatMapResponse mapAfterExpiry = bookingService.getSeatMap(showtimeId);
        assertThat(mapAfterExpiry.seats().stream()
                .filter(s -> s.code().equals("B1"))
                .findFirst().orElseThrow().status()).isEqualTo(SeatStatus.AVAILABLE);

        // Late PaymentSucceeded after expiry -> RefundRequested outbox event published
        UUID latePaymentId = UUID.randomUUID();
        EventEnvelope latePayment = eventJson.envelope(
                Topics.EventTypes.PAYMENT_SUCCEEDED,
                created.id().toString(),
                new Events.PaymentSucceeded(
                        created.id(), latePaymentId, created.totalAmount(), "VND", "MOCK_CARD", "TX-LATE"));
        kafkaTemplate.send(Topics.PAYMENT_EVENTS, created.id().toString(), eventJson.write(latePayment))
                .get(10, TimeUnit.SECONDS);

        try (KafkaConsumer<String, String> consumer = newBookingEventsConsumer()) {
            List<EventEnvelope> seen = new ArrayList<>();
            await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> {
                seen.addAll(pollBookingEvents(consumer, Duration.ofMillis(500)));
                assertThat(seen).anySatisfy(env -> {
                    assertThat(env.eventType()).isEqualTo(Topics.EventTypes.BOOKING_EXPIRED);
                    assertThat(env.aggregateId()).isEqualTo(created.id().toString());
                });
                assertThat(seen).anySatisfy(env -> {
                    assertThat(env.eventType()).isEqualTo(Topics.EventTypes.REFUND_REQUESTED);
                    assertThat(env.aggregateId()).isEqualTo(created.id().toString());
                });
            });
        }
    }

    @Test
    void idempotencyKeyReturnsSameBookingOnRetry() {
        long showtimeId = 1004L;
        when(showtimeClient.getShowtime(showtimeId)).thenReturn(showtime(showtimeId, false));

        HttpEntity<CreateBookingRequest> requestEntity = new HttpEntity<>(
                new CreateBookingRequest(showtimeId, List.of("A2")),
                authHeaders("user3.USER", "idem-retry-123"));

        ResponseEntity<BookingDto> first = restTemplate.exchange(
                "/api/bookings", HttpMethod.POST, requestEntity, BookingDto.class);
        ResponseEntity<BookingDto> second = restTemplate.exchange(
                "/api/bookings", HttpMethod.POST, requestEntity, BookingDto.class);

        assertThat(first.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(second.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(first.getBody()).isNotNull();
        assertThat(second.getBody()).isNotNull();
        assertThat(second.getBody().id()).isEqualTo(first.getBody().id());

        Integer count = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM booking WHERE showtime_id = ?", Integer.class, showtimeId);
        assertThat(count).isEqualTo(1);
    }

    @Test
    void hotShowtimeRequiresAdmittedVirtualQueueToken() {
        long showtimeId = 1005L;
        when(showtimeClient.getShowtime(showtimeId)).thenReturn(showtime(showtimeId, true));

        // Without X-Queue-Token -> 403 QUEUE_TOKEN_REQUIRED
        ResponseEntity<ProblemDetail> forbiddenResp = restTemplate.exchange(
                "/api/bookings",
                HttpMethod.POST,
                new HttpEntity<>(new CreateBookingRequest(showtimeId, List.of("A1")),
                        authHeaders("user4.USER", "hot-key-1")),
                ProblemDetail.class);
        assertThat(forbiddenResp.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(forbiddenResp.getBody()).isNotNull();
        assertThat(forbiddenResp.getBody().getProperties()).containsEntry("code", "QUEUE_TOKEN_REQUIRED");

        // Join queue
        ResponseEntity<QueueJoinResponse> joinResp = restTemplate.exchange(
                "/api/bookings/queue/" + showtimeId + "/join",
                HttpMethod.POST,
                new HttpEntity<>(authHeaders("user4.USER", null)),
                QueueJoinResponse.class);
        assertThat(joinResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        QueueJoinResponse joined = joinResp.getBody();
        assertThat(joined).isNotNull();
        assertThat(joined.admitted()).isFalse();
        assertThat(joined.position()).isEqualTo(1L);

        // Admit via scheduled job
        assertThat(queueAdmitterJob.admitOnce()).isGreaterThanOrEqualTo(1);

        ResponseEntity<QueueStatusResponse> statusResp = restTemplate.exchange(
                "/api/bookings/queue/" + showtimeId + "/status?token=" + joined.token(),
                HttpMethod.GET,
                new HttpEntity<>(authHeaders("user4.USER", null)),
                QueueStatusResponse.class);
        assertThat(statusResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(statusResp.getBody().admitted()).isTrue();

        // Now booking with X-Queue-Token succeeds
        HttpHeaders withQueue = authHeaders("user4.USER", "hot-key-2");
        withQueue.set("X-Queue-Token", joined.token());
        ResponseEntity<BookingDto> okResp = restTemplate.exchange(
                "/api/bookings",
                HttpMethod.POST,
                new HttpEntity<>(new CreateBookingRequest(showtimeId, List.of("A1")), withQueue),
                BookingDto.class);
        assertThat(okResp.getStatusCode()).isEqualTo(HttpStatus.CREATED);
    }

    @Test
    void soldSeatDbUniqueViolationCompensatesWithCancelAndRefundRequested() throws Exception {
        long showtimeId = 1006L;
        when(showtimeClient.getShowtime(showtimeId)).thenReturn(showtime(showtimeId, false));

        // Create booking A and booking B; simulate Redis loss so B gets created even though A already sold C1
        BookingDto bookingA = bookingService.createBooking(
                new CreateBookingRequest(showtimeId, List.of("C1")),
                "conflict-a", null, "userA", "a@cinema.local", "userA");
        soldSeatRepository.saveAndFlush(new SoldSeat(showtimeId, "C1", bookingA.id(), Instant.now()));
        // Wipe Redis keys to simulate catastrophic Redis flush before booking B holds C1
        redisTemplate.delete(SeatHoldStore.holdKey(showtimeId, "C1"));
        redisTemplate.delete(SeatHoldStore.soldKey(showtimeId));
        // Mark hydrated so SeatHoldStore skips re-hydration and lets B create a PENDING booking on C1
        redisTemplate.opsForValue().set("seat:sold:hydrated:" + showtimeId, "1", Duration.ofSeconds(30));

        BookingDto bookingB = bookingService.createBooking(
                new CreateBookingRequest(showtimeId, List.of("C1")),
                "conflict-b", null, "userB", "b@cinema.local", "userB");

        // Now PaymentSucceeded arrives for B -> DB UNIQUE(showtime_id, seat_code) catches it -> CANCELLED + RefundRequested
        UUID paymentB = UUID.randomUUID();
        EventEnvelope env = eventJson.envelope(
                Topics.EventTypes.PAYMENT_SUCCEEDED,
                bookingB.id().toString(),
                new Events.PaymentSucceeded(
                        bookingB.id(), paymentB, bookingB.totalAmount(), "VND", "MOCK_CARD", "TX-DUP-SEAT"));
        kafkaTemplate.send(Topics.PAYMENT_EVENTS, bookingB.id().toString(), eventJson.write(env))
                .get(10, TimeUnit.SECONDS);

        await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> {
            Booking reloaded = bookingRepository.findWithSeatsById(bookingB.id()).orElseThrow();
            assertThat(reloaded.getStatus()).isEqualTo(BookingStatus.CANCELLED);
        });

        Integer refundOutbox = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM outbox_event WHERE aggregate_id = ? AND event_type = ?",
                Integer.class, bookingB.id().toString(), Topics.EventTypes.REFUND_REQUESTED);
        assertThat(refundOutbox).isEqualTo(1);
    }
}
