package com.cinema.booking.domain;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import org.hibernate.annotations.BatchSize;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Aggregate root for a ticket booking. Uses optimistic locking ({@link #version}) so concurrent
 * payment confirmation and TTL expiry cannot both transition the same booking.
 */
@Entity
@Table(name = "booking")
public class Booking {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "user_id", nullable = false, length = 100)
    private String userId;

    @Column(name = "user_email", length = 255)
    private String userEmail;

    @Column(name = "username", length = 100)
    private String username;

    @Column(name = "showtime_id", nullable = false)
    private Long showtimeId;

    @Column(name = "movie_title", nullable = false, length = 255)
    private String movieTitle;

    @Column(name = "cinema_name", nullable = false, length = 255)
    private String cinemaName;

    @Column(name = "hall_name", nullable = false, length = 100)
    private String hallName;

    @Column(name = "start_time", nullable = false)
    private Instant startTime;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 32)
    private BookingStatus status;

    @Column(name = "total_amount", nullable = false, precision = 15, scale = 2)
    private BigDecimal totalAmount;

    @Column(name = "currency", nullable = false, length = 10)
    private String currency;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "ticket_code", unique = true, length = 64)
    private String ticketCode;

    @Column(name = "payment_id")
    private UUID paymentId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    @OneToMany(mappedBy = "booking", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
    @OrderBy("seatCode ASC")
    @BatchSize(size = 50)
    private List<BookingSeat> seats = new ArrayList<>();

    protected Booking() {
    }

    public static Booking createPending(
            UUID id,
            String userId,
            String userEmail,
            String username,
            ShowtimeLayout showtime,
            List<ShowtimeLayout.SeatLayout> selectedSeats,
            String currency,
            Instant now,
            Instant expiresAt) {
        Objects.requireNonNull(id, "booking id is required");
        Objects.requireNonNull(userId, "userId is required");
        Objects.requireNonNull(showtime, "showtime is required");
        if (selectedSeats == null || selectedSeats.isEmpty()) {
            throw new IllegalArgumentException("At least one seat is required");
        }

        Booking booking = new Booking();
        booking.id = id;
        booking.userId = userId;
        booking.userEmail = userEmail;
        booking.username = username;
        booking.showtimeId = showtime.id();
        booking.movieTitle = showtime.movieTitle();
        booking.cinemaName = showtime.cinemaName();
        booking.hallName = showtime.hallName();
        booking.startTime = showtime.startTime();
        booking.status = BookingStatus.PENDING;
        booking.currency = currency;
        booking.expiresAt = expiresAt;
        booking.createdAt = now;
        booking.updatedAt = now;

        BigDecimal total = BigDecimal.ZERO;
        for (ShowtimeLayout.SeatLayout seat : selectedSeats) {
            booking.seats.add(new BookingSeat(booking, seat.code(), seat.type(), seat.price()));
            total = total.add(seat.price());
        }
        booking.totalAmount = total;
        return booking;
    }

    public static BigDecimal calculateTotal(List<ShowtimeLayout.SeatLayout> seats) {
        if (seats == null || seats.isEmpty()) {
            return BigDecimal.ZERO;
        }
        return seats.stream()
                .map(ShowtimeLayout.SeatLayout::price)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    public void confirm(UUID paymentId, String ticketCode, Instant now) {
        transitionTo(BookingStatus.CONFIRMED, now);
        this.paymentId = Objects.requireNonNull(paymentId, "paymentId is required");
        this.ticketCode = Objects.requireNonNull(ticketCode, "ticketCode is required");
    }

    public void cancel(Instant now) {
        transitionTo(BookingStatus.CANCELLED, now);
    }

    public void cancelWithPayment(UUID paymentId, Instant now) {
        transitionTo(BookingStatus.CANCELLED, now);
        this.paymentId = paymentId;
    }

    public void expire(Instant now) {
        transitionTo(BookingStatus.EXPIRED, now);
    }

    public void checkIn(Instant now) {
        transitionTo(BookingStatus.CHECKED_IN, now);
    }

    private void transitionTo(BookingStatus target, Instant now) {
        if (!status.canTransitionTo(target)) {
            throw new IllegalStateException("Cannot transition booking " + id + " from " + status + " to " + target);
        }
        this.status = target;
        this.updatedAt = now;
    }

    public List<String> seatCodes() {
        return seats.stream().map(BookingSeat::getSeatCode).toList();
    }

    public UUID getId() {
        return id;
    }

    public String getUserId() {
        return userId;
    }

    public String getUserEmail() {
        return userEmail;
    }

    public String getUsername() {
        return username;
    }

    public Long getShowtimeId() {
        return showtimeId;
    }

    public String getMovieTitle() {
        return movieTitle;
    }

    public String getCinemaName() {
        return cinemaName;
    }

    public String getHallName() {
        return hallName;
    }

    public Instant getStartTime() {
        return startTime;
    }

    public BookingStatus getStatus() {
        return status;
    }

    public BigDecimal getTotalAmount() {
        return totalAmount;
    }

    public String getCurrency() {
        return currency;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public String getTicketCode() {
        return ticketCode;
    }

    public UUID getPaymentId() {
        return paymentId;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public long getVersion() {
        return version;
    }

    public List<BookingSeat> getSeats() {
        return Collections.unmodifiableList(seats);
    }
}
