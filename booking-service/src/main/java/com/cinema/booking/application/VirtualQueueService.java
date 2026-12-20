package com.cinema.booking.application;

import com.cinema.booking.api.dto.QueueJoinResponse;
import com.cinema.booking.api.dto.QueueStatusResponse;
import com.cinema.booking.config.BookingProperties;
import com.cinema.booking.domain.ShowtimeLayout;
import com.cinema.booking.infrastructure.grpc.ShowtimeClient;
import com.cinema.booking.infrastructure.redis.VirtualQueueStore;
import com.cinema.common.web.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.util.OptionalLong;
import java.util.UUID;

@Service
public class VirtualQueueService {

    private final ShowtimeClient showtimeClient;
    private final VirtualQueueStore queueStore;
    private final BookingProperties properties;

    public VirtualQueueService(
            ShowtimeClient showtimeClient,
            VirtualQueueStore queueStore,
            BookingProperties properties) {
        this.showtimeClient = showtimeClient;
        this.queueStore = queueStore;
        this.properties = properties;
    }

    public QueueJoinResponse join(long showtimeId) {
        ShowtimeLayout showtime = showtimeClient.getShowtime(showtimeId);
        String token = UUID.randomUUID().toString();
        if (!showtime.hot()) {
            queueStore.admitToken(showtimeId, token);
            return new QueueJoinResponse(token, 0, true);
        }
        long position = queueStore.enqueue(showtimeId, token, System.currentTimeMillis());
        return new QueueJoinResponse(token, position, false);
    }

    public QueueStatusResponse status(long showtimeId, String token) {
        if (token == null || token.isBlank()) {
            throw ApiException.badRequest("QUEUE_TOKEN_REQUIRED", "Query parameter 'token' is required");
        }
        if (queueStore.isAdmitted(showtimeId, token)) {
            return new QueueStatusResponse(0, true, 0);
        }
        OptionalLong position = queueStore.waitingPosition(showtimeId, token);
        if (position.isEmpty()) {
            throw ApiException.notFound("Queue token", token);
        }
        long pos = position.getAsLong();
        int rate = Math.max(1, properties.queueAdmitPerSecond());
        long estimatedWaitSeconds = Math.max(1L, (long) Math.ceil((double) pos / rate));
        return new QueueStatusResponse(pos, false, estimatedWaitSeconds);
    }

    public void verifyAdmittedIfHot(ShowtimeLayout showtime, String queueToken) {
        if (!showtime.hot()) {
            return;
        }
        if (!queueStore.isAdmitted(showtime.id(), queueToken)) {
            throw new ApiException(
                    HttpStatus.FORBIDDEN,
                    "QUEUE_TOKEN_REQUIRED",
                    "A valid admitted X-Queue-Token for showtime " + showtime.id() + " is required");
        }
    }
}
