package com.cinema.booking.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.time.Instant;
import java.util.UUID;

/**
 * Confirmed sold seat record. The UNIQUE (showtime_id, seat_code) constraint serves as the final
 * database-level safeguard against double-selling even if Redis state is lost or a late payment races.
 */
@Entity
@Table(
        name = "sold_seat",
        uniqueConstraints = @UniqueConstraint(
                name = "uq_sold_seat_showtime_code",
                columnNames = {"showtime_id", "seat_code"}
        )
)
public class SoldSeat {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "showtime_id", nullable = false)
    private Long showtimeId;

    @Column(name = "seat_code", nullable = false, length = 16)
    private String seatCode;

    @Column(name = "booking_id", nullable = false)
    private UUID bookingId;

    @Column(name = "sold_at", nullable = false)
    private Instant soldAt;

    protected SoldSeat() {
    }

    public SoldSeat(Long showtimeId, String seatCode, UUID bookingId, Instant soldAt) {
        this.showtimeId = showtimeId;
        this.seatCode = seatCode;
        this.bookingId = bookingId;
        this.soldAt = soldAt;
    }

    public Long getId() {
        return id;
    }

    public Long getShowtimeId() {
        return showtimeId;
    }

    public String getSeatCode() {
        return seatCode;
    }

    public UUID getBookingId() {
        return bookingId;
    }

    public Instant getSoldAt() {
        return soldAt;
    }
}
