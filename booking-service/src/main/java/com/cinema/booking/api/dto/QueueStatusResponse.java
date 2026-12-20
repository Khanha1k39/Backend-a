package com.cinema.booking.api.dto;

public record QueueStatusResponse(
        long position,
        boolean admitted,
        long estimatedWaitSeconds) {
}
