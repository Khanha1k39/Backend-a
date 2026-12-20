package com.cinema.booking.infrastructure.redis;

import com.cinema.booking.config.BookingProperties;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ZSetOperations;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Collections;
import java.util.OptionalLong;
import java.util.Set;

/**
 * Redis ZSET virtual waiting room for hot showtimes (SPEC §6 & §8):
 * <ul>
 *   <li>{@code queue:{showtimeId}} — ZSET mapping queue token -> join timestamp (ms)</li>
 *   <li>{@code queue:admitted:{showtimeId}:{token}} — string with EX 600s when admitted</li>
 *   <li>{@code queue:active-showtimes} — set of showtimeIds with pending queue entries</li>
 * </ul>
 */
@Component
public class VirtualQueueStore {

    private static final String QUEUE_KEY_PREFIX = "queue:";
    private static final String ADMITTED_KEY_PREFIX = "queue:admitted:";
    private static final String ACTIVE_SHOWTIMES_KEY = "queue:active-showtimes";

    private final StringRedisTemplate redisTemplate;
    private final Duration admittedTtl;

    public VirtualQueueStore(StringRedisTemplate redisTemplate, BookingProperties properties) {
        this.redisTemplate = redisTemplate;
        this.admittedTtl = Duration.ofSeconds(properties.queueAdmittedTtlSeconds());
    }

    /** Enqueues a token into the showtime waiting room and returns its 1-based position. */
    public long enqueue(long showtimeId, String token, long joinTimestampMs) {
        String qKey = queueKey(showtimeId);
        redisTemplate.opsForZSet().add(qKey, token, joinTimestampMs);
        redisTemplate.opsForSet().add(ACTIVE_SHOWTIMES_KEY, String.valueOf(showtimeId));
        Long rank = redisTemplate.opsForZSet().rank(qKey, token);
        return rank == null ? 1L : rank + 1L;
    }

    /** Immediately marks a token as admitted (e.g., non-hot showtimes or admitted by scheduler). */
    public void admitToken(long showtimeId, String token) {
        redisTemplate.opsForValue().set(admittedKey(showtimeId, token), "1", admittedTtl);
    }

    public boolean isAdmitted(long showtimeId, String token) {
        if (token == null || token.isBlank()) {
            return false;
        }
        return Boolean.TRUE.equals(redisTemplate.hasKey(admittedKey(showtimeId, token)));
    }

    /** Returns 1-based waiting position, or empty if the token is not currently waiting. */
    public OptionalLong waitingPosition(long showtimeId, String token) {
        Long rank = redisTemplate.opsForZSet().rank(queueKey(showtimeId), token);
        return rank == null ? OptionalLong.empty() : OptionalLong.of(rank + 1L);
    }

    public Set<String> activeShowtimeIds() {
        Set<String> members = redisTemplate.opsForSet().members(ACTIVE_SHOWTIMES_KEY);
        return members == null ? Collections.emptySet() : members;
    }

    /**
     * Pops up to {@code count} oldest tokens from {@code queue:{showtimeId}} and marks each as
     * admitted for {@link #admittedTtl}.
     */
    public int admitNextBatch(long showtimeId, int count) {
        if (count <= 0) {
            return 0;
        }
        String qKey = queueKey(showtimeId);
        Set<ZSetOperations.TypedTuple<String>> popped = redisTemplate.opsForZSet().popMin(qKey, count);
        int admitted = 0;
        if (popped != null) {
            for (ZSetOperations.TypedTuple<String> entry : popped) {
                if (entry.getValue() != null) {
                    admitToken(showtimeId, entry.getValue());
                    admitted++;
                }
            }
        }
        Long remaining = redisTemplate.opsForZSet().zCard(qKey);
        if (remaining == null || remaining == 0L) {
            redisTemplate.opsForSet().remove(ACTIVE_SHOWTIMES_KEY, String.valueOf(showtimeId));
        }
        return admitted;
    }

    public static String queueKey(long showtimeId) {
        return QUEUE_KEY_PREFIX + showtimeId;
    }

    public static String admittedKey(long showtimeId, String token) {
        return ADMITTED_KEY_PREFIX + showtimeId + ":" + token;
    }
}
