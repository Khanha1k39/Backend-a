package com.cinema.booking.api.dto;

public record QueueJoinResponse(
        String token,
        long position,
        boolean admitted) {
}
