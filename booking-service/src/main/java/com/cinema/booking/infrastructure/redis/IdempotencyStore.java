package com.cinema.booking.infrastructure.redis;

import com.cinema.booking.config.BookingProperties;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Optional;
import java.util.UUID;

/**
 * Redis idempotency store for {@code POST /api/bookings} using {@code idem:booking:{userId}:{key}}
 * with 24h TTL (SPEC §8). Uses a short-lived {@code IN_PROGRESS} sentinel to prevent duplicate
 * concurrent submissions from racing past the check.
 */
@Component
public class IdempotencyStore {

    private static final String KEY_PREFIX = "idem:booking:";
    private static final String IN_PROGRESS = "IN_PROGRESS";
    private static final Duration IN_PROGRESS_TTL = Duration.ofSeconds(30);

    private final StringRedisTemplate redisTemplate;
    private final Duration ttl;

    public IdempotencyStore(StringRedisTemplate redisTemplate, BookingProperties properties) {
        this.redisTemplate = redisTemplate;
        this.ttl = Duration.ofHours(properties.idempotencyTtlHours());
    }

    public sealed interface AcquireResult permits AcquireResult.Acquired, AcquireResult.Existing, AcquireResult.InProgress {
        record Acquired() implements AcquireResult {
        }

        record Existing(UUID bookingId) implements AcquireResult {
        }

        record InProgress() implements AcquireResult {
        }
    }

    public AcquireResult tryAcquire(String userId, String idempotencyKey) {
        String key = redisKey(userId, idempotencyKey);
        Boolean acquired = redisTemplate.opsForValue().setIfAbsent(key, IN_PROGRESS, IN_PROGRESS_TTL);
        if (Boolean.TRUE.equals(acquired)) {
            return new AcquireResult.Acquired();
        }
        String existing = redisTemplate.opsForValue().get(key);
        if (existing == null) {
            // Key expired between setIfAbsent and get; try once more.
            if (Boolean.TRUE.equals(redisTemplate.opsForValue().setIfAbsent(key, IN_PROGRESS, IN_PROGRESS_TTL))) {
                return new AcquireResult.Acquired();
            }
            existing = redisTemplate.opsForValue().get(key);
        }
        if (existing == null || IN_PROGRESS.equals(existing)) {
            return new AcquireResult.InProgress();
        }
        return new AcquireResult.Existing(UUID.fromString(existing));
    }

    public Optional<UUID> findExistingBookingId(String userId, String idempotencyKey) {
        String value = redisTemplate.opsForValue().get(redisKey(userId, idempotencyKey));
        if (value == null || IN_PROGRESS.equals(value)) {
            return Optional.empty();
        }
        return Optional.of(UUID.fromString(value));
    }

    public void recordBooking(String userId, String idempotencyKey, UUID bookingId) {
        redisTemplate.opsForValue().set(redisKey(userId, idempotencyKey), bookingId.toString(), ttl);
    }

    public void releaseInProgress(String userId, String idempotencyKey) {
        String key = redisKey(userId, idempotencyKey);
        String current = redisTemplate.opsForValue().get(key);
        if (IN_PROGRESS.equals(current)) {
            redisTemplate.delete(key);
        }
    }

    public static String redisKey(String userId, String idempotencyKey) {
        return KEY_PREFIX + userId + ":" + idempotencyKey;
    }
}
