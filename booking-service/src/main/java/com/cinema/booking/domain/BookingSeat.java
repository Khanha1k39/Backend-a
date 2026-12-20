package com.cinema.booking.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.math.BigDecimal;

@Entity
@Table(name = "booking_seat")
public class BookingSeat {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "booking_id", nullable = false)
    private Booking booking;

    @Column(name = "seat_code", nullable = false, length = 16)
    private String seatCode;

    @Column(name = "seat_type", nullable = false, length = 32)
    private String seatType;

    @Column(name = "price", nullable = false, precision = 15, scale = 2)
    private BigDecimal price;

    protected BookingSeat() {
    }

    public BookingSeat(Booking booking, String seatCode, String seatType, BigDecimal price) {
        this.booking = booking;
        this.seatCode = seatCode;
        this.seatType = seatType;
        this.price = price;
    }

    public Long getId() {
        return id;
    }

    public Booking getBooking() {
        return booking;
    }

    public String getSeatCode() {
        return seatCode;
    }

    public String getSeatType() {
        return seatType;
    }

    public BigDecimal getPrice() {
        return price;
    }
}
