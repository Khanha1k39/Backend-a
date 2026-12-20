package com.cinema.notification.api;

import com.cinema.notification.domain.Notification;
import com.cinema.notification.domain.NotificationChannel;
import com.cinema.notification.domain.NotificationStatus;

import java.time.Instant;
import java.util.UUID;

public record NotificationDto(
        UUID id,
        String type,
        String subject,
        NotificationChannel channel,
        NotificationStatus status,
        Instant createdAt) {

    public static NotificationDto from(Notification n) {
        return new NotificationDto(
                n.getId(),
                n.getType(),
                n.getSubject(),
                n.getChannel(),
                n.getStatus(),
                n.getCreatedAt());
    }
}
