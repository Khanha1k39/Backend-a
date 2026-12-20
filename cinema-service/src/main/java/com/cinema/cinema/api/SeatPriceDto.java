package com.cinema.cinema.api;

import com.cinema.cinema.domain.Seat;
import com.cinema.cinema.domain.SeatType;

import java.math.BigDecimal;

public record SeatPriceDto(String code, String row, int number, SeatType type, BigDecimal price) {

    public static SeatPriceDto from(Seat seat, BigDecimal basePrice) {
        return new SeatPriceDto(
                seat.getCode(),
                seat.getRowLabel(),
                seat.getSeatNumber(),
                seat.getSeatType(),
                seat.getSeatType().priceFor(basePrice)
        );
    }
}
