package com.cinema.notification.domain;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.UUID;

@Document(collection = "notifications")
public class Notification {

    @Id
    private UUID id;

    @Indexed
    private String userId;

    private String email;

    private String type;

    private String subject;

    private NotificationChannel channel;

    private NotificationStatus status;

    private String error;

    private Instant createdAt;

    protected Notification() {
    }

    public static Notification sent(String userId, String email, String type, String subject) {
        Notification n = new Notification();
        n.id = UUID.randomUUID();
        n.userId = userId;
        n.email = email;
        n.type = type;
        n.subject = subject;
        n.channel = NotificationChannel.EMAIL;
        n.status = NotificationStatus.SENT;
        n.createdAt = Instant.now();
        return n;
    }

    public static Notification failed(String userId, String email, String type, String subject, String error) {
        Notification n = new Notification();
        n.id = UUID.randomUUID();
        n.userId = userId;
        n.email = email;
        n.type = type;
        n.subject = subject;
        n.channel = NotificationChannel.EMAIL;
        n.status = NotificationStatus.FAILED;
        n.error = error;
        n.createdAt = Instant.now();
        return n;
    }

    public UUID getId() {
        return id;
    }

    public String getUserId() {
        return userId;
    }

    public String getEmail() {
        return email;
    }

    public String getType() {
        return type;
    }

    public String getSubject() {
        return subject;
    }

    public NotificationChannel getChannel() {
        return channel;
    }

    public NotificationStatus getStatus() {
        return status;
    }

    public String getError() {
        return error;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
