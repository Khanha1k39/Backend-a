package com.cinema.booking.application;

import com.cinema.booking.api.dto.BookingDto;
import com.cinema.booking.api.dto.BookingStatsDto;
import com.cinema.booking.api.dto.CreateBookingRequest;
import com.cinema.booking.api.dto.SeatAvailabilityDto;
import com.cinema.booking.api.dto.SeatMapResponse;
import com.cinema.booking.config.BookingMetrics;
import com.cinema.booking.config.BookingProperties;
import com.cinema.booking.domain.Booking;
import com.cinema.booking.domain.BookingStatus;
import com.cinema.booking.domain.SeatStatus;
import com.cinema.booking.domain.ShowtimeLayout;
import com.cinema.booking.infrastructure.grpc.ShowtimeClient;
import com.cinema.booking.infrastructure.persistence.BookingRepository;
import com.cinema.booking.infrastructure.redis.IdempotencyStore;
import com.cinema.booking.infrastructure.redis.SeatHoldStore;
import com.cinema.booking.infrastructure.redis.SeatUpdatePublisher;
import com.cinema.common.event.Events;
import com.cinema.common.event.Topics;
import com.cinema.common.outbox.OutboxWriter;
import com.cinema.common.web.ApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Service
public class BookingService {

    private static final Logger log = LoggerFactory.getLogger(BookingService.class);

    private final ShowtimeClient showtimeClient;
    private final SeatHoldStore seatHoldStore;
    private final IdempotencyStore idempotencyStore;
    private final VirtualQueueService virtualQueueService;
    private final BookingPersistenceService persistenceService;
    private final BookingRepository bookingRepository;
    private final OutboxWriter outboxWriter;
    private final SeatUpdatePublisher seatUpdatePublisher;
    private final BookingMapper mapper;
    private final BookingMetrics metrics;
    private final BookingProperties properties;

    public BookingService(
            ShowtimeClient showtimeClient,
            SeatHoldStore seatHoldStore,
            IdempotencyStore idempotencyStore,
            VirtualQueueService virtualQueueService,
            BookingPersistenceService persistenceService,
            BookingRepository bookingRepository,
            OutboxWriter outboxWriter,
            SeatUpdatePublisher seatUpdatePublisher,
            BookingMapper mapper,
            BookingMetrics metrics,
            BookingProperties properties) {
        this.showtimeClient = showtimeClient;
        this.seatHoldStore = seatHoldStore;
        this.idempotencyStore = idempotencyStore;
        this.virtualQueueService = virtualQueueService;
        this.persistenceService = persistenceService;
        this.bookingRepository = bookingRepository;
        this.outboxWriter = outboxWriter;
        this.seatUpdatePublisher = seatUpdatePublisher;
        this.mapper = mapper;
        this.metrics = metrics;
        this.properties = properties;
    }

    public SeatMapResponse getSeatMap(long showtimeId) {
        ShowtimeLayout layout = showtimeClient.getShowtime(showtimeId);
        List<String> allCodes = layout.seats().stream()
                .map(ShowtimeLayout.SeatLayout::code)
                .toList();
        Map<String, SeatStatus> statuses = seatHoldStore.getSeatStatuses(showtimeId, allCodes);

        List<SeatAvailabilityDto> seats = layout.seats().stream()
                .map(s -> new SeatAvailabilityDto(
                        s.code(),
                        s.row(),
                        s.number(),
                        s.type(),
                        s.price(),
                        statuses.getOrDefault(s.code(), SeatStatus.AVAILABLE)))
                .toList();

        return new SeatMapResponse(
                mapper.toShowtimeDto(layout),
                properties.holdTtlSeconds(),
                seats);
    }

    public BookingDto createBooking(
            CreateBookingRequest request,
            String idempotencyKey,
            String queueToken,
            String userId,
            String userEmail,
            String username) {
        if (!StringUtils.hasText(idempotencyKey)) {
            throw ApiException.badRequest("IDEMPOTENCY_KEY_REQUIRED", "Idempotency-Key header is required");
        }

        List<String> requestedSeats = validateAndNormalizeSeats(request.seatCodes());

        IdempotencyStore.AcquireResult acquire = idempotencyStore.tryAcquire(userId, idempotencyKey);
        if (acquire instanceof IdempotencyStore.AcquireResult.Existing existing) {
            return loadExistingBooking(existing.bookingId());
        }
        if (acquire instanceof IdempotencyStore.AcquireResult.InProgress) {
            Optional<UUID> resolved = waitForInFlightBooking(userId, idempotencyKey);
            if (resolved.isPresent()) {
                return loadExistingBooking(resolved.get());
            }
            throw ApiException.conflict("IDEMPOTENCY_IN_PROGRESS", "A booking with this Idempotency-Key is already in progress");
        }

        UUID bookingId = UUID.randomUUID();
        boolean seatsHeldInRedis = false;
        Long showtimeId = request.showtimeId();

        try {
            ShowtimeLayout showtime = showtimeClient.getShowtime(showtimeId);
            virtualQueueService.verifyAdmittedIfHot(showtime, queueToken);

            Map<String, ShowtimeLayout.SeatLayout> layoutSeats = showtime.seatMap();
            List<ShowtimeLayout.SeatLayout> selectedSeats = new ArrayList<>(requestedSeats.size());
            List<String> unknownSeats = new ArrayList<>();
            for (String code : requestedSeats) {
                ShowtimeLayout.SeatLayout seat = layoutSeats.get(code);
                if (seat == null) {
                    unknownSeats.add(code);
                } else {
                    selectedSeats.add(seat);
                }
            }
            if (!unknownSeats.isEmpty()) {
                throw new ApiException(
                        HttpStatus.BAD_REQUEST,
                        "INVALID_SEATS",
                        "Seats do not exist for showtime " + showtimeId + ": " + unknownSeats,
                        Map.of("invalidSeats", unknownSeats));
            }

            List<String> conflicts = seatHoldStore.holdSeats(showtimeId, requestedSeats, bookingId);
            if (!conflicts.isEmpty()) {
                metrics.recordSeatConflict();
                throw new ApiException(
                        HttpStatus.CONFLICT,
                        "SEATS_UNAVAILABLE",
                        "One or more selected seats are already held or sold",
                        Map.of("unavailableSeats", conflicts));
            }
            seatsHeldInRedis = true;

            Instant now = Instant.now();
            Instant expiresAt = now.plusSeconds(properties.holdTtlSeconds());

            Booking saved = persistenceService.persistPendingBooking(
                    bookingId,
                    userId,
                    userEmail,
                    username,
                    showtime,
                    selectedSeats,
                    now,
                    expiresAt);

            idempotencyStore.recordBooking(userId, idempotencyKey, saved.getId());
            return mapper.toDto(saved);
        } catch (RuntimeException ex) {
            if (seatsHeldInRedis) {
                try {
                    seatHoldStore.releaseSeats(showtimeId, requestedSeats, bookingId);
                } catch (Exception releaseEx) {
                    log.warn("Failed to release Redis holds after booking creation error for {}: {}",
                            bookingId, releaseEx.getMessage());
                }
            }
            idempotencyStore.releaseInProgress(userId, idempotencyKey);
            throw ex;
        }
    }

    @Transactional(readOnly = true)
    public List<BookingDto> getMyBookings(String userId) {
        return bookingRepository.findByUserIdOrderByCreatedAtDesc(userId).stream()
                .map(mapper::toDto)
                .toList();
    }

    @Transactional(readOnly = true)
    public BookingDto getBooking(UUID bookingId, String userId, boolean isStaffOrAdmin) {
        Booking booking = bookingRepository.findWithSeatsById(bookingId)
                .orElseThrow(() -> ApiException.notFound("Booking", bookingId));
        if (!isStaffOrAdmin && !booking.getUserId().equals(userId)) {
            throw ApiException.forbidden("You do not have permission to view this booking");
        }
        return mapper.toDto(booking);
    }

    @Transactional
    public BookingDto cancelBooking(UUID bookingId, String userId) {
        Booking booking = bookingRepository.findWithSeatsById(bookingId)
                .orElseThrow(() -> ApiException.notFound("Booking", bookingId));
        if (!booking.getUserId().equals(userId)) {
            throw ApiException.forbidden("You can only cancel your own booking");
        }
        if (booking.getStatus() != BookingStatus.PENDING) {
            throw ApiException.conflict(
                    "BOOKING_NOT_CANCELLABLE",
                    "Only PENDING bookings can be cancelled (current status: " + booking.getStatus() + ")");
        }

        booking.cancel(Instant.now());
        Booking saved = bookingRepository.saveAndFlush(booking);

        outboxWriter.write(
                Topics.BOOKING_EVENTS,
                Topics.EventTypes.BOOKING_CANCELLED,
                saved.getId().toString(),
                new Events.BookingCancelled(saved.getId(), saved.getUserId(), saved.getUserEmail(), "Cancelled by user"));

        List<String> seatCodes = saved.seatCodes();
        Long showtimeId = saved.getShowtimeId();
        UUID id = saved.getId();

        Runnable afterCommit = () -> {
            seatHoldStore.releaseSeats(showtimeId, seatCodes, id);
            seatUpdatePublisher.publishNow(new com.cinema.booking.infrastructure.redis.SeatUpdateMessage(
                    showtimeId, seatCodes, SeatStatus.AVAILABLE));
            metrics.recordCancelled(seatCodes.size());
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    afterCommit.run();
                }
            });
        } else {
            afterCommit.run();
        }

        return mapper.toDto(saved);
    }

    @Transactional(readOnly = true)
    public Page<BookingDto> listBookings(BookingStatus status, Pageable pageable) {
        Page<Booking> page = (status != null)
                ? bookingRepository.findByStatus(status, pageable)
                : bookingRepository.findAll(pageable);
        return page.map(mapper::toDto);
    }

    @Transactional(readOnly = true)
    public BookingStatsDto getStats() {
        Map<BookingStatus, Long> counts = new EnumMap<>(BookingStatus.class);
        for (BookingStatus status : BookingStatus.values()) {
            counts.put(status, 0L);
        }
        long total = 0;
        for (BookingRepository.StatusCountProjection row : bookingRepository.countGroupedByStatus()) {
            counts.put(row.getStatus(), row.getCount());
            total += row.getCount();
        }
        BigDecimal revenue = bookingRepository.sumConfirmedRevenue();
        if (revenue == null) {
            revenue = BigDecimal.ZERO;
        }
        return new BookingStatsDto(total, counts, revenue, properties.currency());
    }

    @Transactional
    public BookingDto checkIn(String ticketCode) {
        Booking booking = bookingRepository.findWithSeatsByTicketCode(ticketCode)
                .orElseThrow(() -> ApiException.notFound("Ticket", ticketCode));
        if (booking.getStatus() == BookingStatus.CHECKED_IN) {
            throw ApiException.conflict("ALREADY_CHECKED_IN", "Ticket " + ticketCode + " has already been checked in");
        }
        if (booking.getStatus() != BookingStatus.CONFIRMED) {
            throw ApiException.conflict(
                    "BOOKING_NOT_CONFIRMED",
                    "Ticket cannot be checked in from status " + booking.getStatus());
        }
        booking.checkIn(Instant.now());
        Booking saved = bookingRepository.saveAndFlush(booking);
        return mapper.toDto(saved);
    }

    private List<String> validateAndNormalizeSeats(List<String> rawSeatCodes) {
        if (rawSeatCodes == null || rawSeatCodes.isEmpty()) {
            throw ApiException.badRequest("INVALID_SEATS", "At least one seat must be selected");
        }
        Set<String> unique = new LinkedHashSet<>();
        for (String raw : rawSeatCodes) {
            if (!StringUtils.hasText(raw)) {
                throw ApiException.badRequest("INVALID_SEATS", "Seat code must not be blank");
            }
            String normalized = raw.trim().toUpperCase();
            if (!unique.add(normalized)) {
                throw ApiException.badRequest("DUPLICATE_SEATS", "Duplicate seat code in request: " + normalized);
            }
        }
        if (unique.size() > properties.maxSeatsPerBooking()) {
            throw ApiException.badRequest(
                    "MAX_SEATS_EXCEEDED",
                    "A maximum of " + properties.maxSeatsPerBooking() + " seats can be booked at once");
        }
        return new ArrayList<>(unique);
    }

    private BookingDto loadExistingBooking(UUID bookingId) {
        Booking existing = bookingRepository.findWithSeatsById(bookingId)
                .orElseThrow(() -> ApiException.notFound("Booking", bookingId));
        return mapper.toDto(existing);
    }

    private Optional<UUID> waitForInFlightBooking(String userId, String idempotencyKey) {
        for (int attempt = 0; attempt < 10; attempt++) {
            try {
                Thread.sleep(50);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return Optional.empty();
            }
            Optional<UUID> existing = idempotencyStore.findExistingBookingId(userId, idempotencyKey);
            if (existing.isPresent()) {
                return existing;
            }
        }
        return Optional.empty();
    }
}
