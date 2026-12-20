package com.cinema.booking.infrastructure.redis;

import com.cinema.booking.config.BookingProperties;
import com.cinema.booking.domain.SeatStatus;
import com.cinema.booking.infrastructure.persistence.SoldSeatRepository;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Redis-backed atomic seat hold/release/confirm store using Lua scripts (SPEC §8).
 * <p>
 * Why Lua: holding N seats must be strictly all-or-nothing across {@code seat:sold:{showtimeId}}
 * and N {@code seat:hold:{showtimeId}:{seatCode}} keys without TOCTOU races between concurrent
 * requests. Releasing must verify the hold is still owned by the same {@code bookingId} so a late
 * expiry/cancel cannot delete a hold acquired by a newer booking.
 */
@Component
public class SeatHoldStore {

    private static final String HOLD_KEY_PREFIX = "seat:hold:";
    private static final String SOLD_KEY_PREFIX = "seat:sold:";
    private static final String SOLD_HYDRATED_PREFIX = "seat:sold:hydrated:";
    private static final Duration HYDRATED_TTL = Duration.ofSeconds(60);

    private final StringRedisTemplate redisTemplate;
    private final SoldSeatRepository soldSeatRepository;
    private final BookingProperties properties;

    private final DefaultRedisScript<List> holdScript;
    private final DefaultRedisScript<Long> releaseScript;
    private final DefaultRedisScript<Long> confirmScript;

    public SeatHoldStore(
            StringRedisTemplate redisTemplate,
            SoldSeatRepository soldSeatRepository,
            BookingProperties properties) {
        this.redisTemplate = redisTemplate;
        this.soldSeatRepository = soldSeatRepository;
        this.properties = properties;

        this.holdScript = new DefaultRedisScript<>();
        this.holdScript.setLocation(new ClassPathResource("redis/hold_seats.lua"));
        this.holdScript.setResultType(List.class);

        this.releaseScript = new DefaultRedisScript<>();
        this.releaseScript.setLocation(new ClassPathResource("redis/release_seats.lua"));
        this.releaseScript.setResultType(Long.class);

        this.confirmScript = new DefaultRedisScript<>();
        this.confirmScript.setLocation(new ClassPathResource("redis/confirm_seats.lua"));
        this.confirmScript.setResultType(Long.class);
    }

    /**
     * Atomically attempts to hold all requested seats for {@code bookingId}.
     *
     * @return empty list if all seats were held; otherwise the list of conflicting seat codes
     *         (in which case zero seats were held).
     */
    @SuppressWarnings("unchecked")
    public List<String> holdSeats(long showtimeId, List<String> seatCodes, UUID bookingId) {
        ensureSoldSetLoaded(showtimeId);

        List<String> keys = new ArrayList<>(seatCodes.size() + 1);
        keys.add(soldKey(showtimeId));
        for (String code : seatCodes) {
            keys.add(holdKey(showtimeId, code));
        }

        Object[] args = new Object[seatCodes.size() + 2];
        args[0] = bookingId.toString();
        args[1] = String.valueOf(properties.holdTtlSeconds());
        for (int i = 0; i < seatCodes.size(); i++) {
            args[i + 2] = seatCodes.get(i);
        }

        List<?> raw = redisTemplate.execute(holdScript, keys, args);
        if (raw == null || raw.isEmpty()) {
            return List.of();
        }
        return raw.stream().map(Object::toString).toList();
    }

    /** Atomically releases only holds still owned by {@code bookingId}. */
    public long releaseSeats(long showtimeId, List<String> seatCodes, UUID bookingId) {
        if (seatCodes == null || seatCodes.isEmpty()) {
            return 0;
        }
        List<String> keys = seatCodes.stream()
                .map(code -> holdKey(showtimeId, code))
                .toList();
        Long released = redisTemplate.execute(releaseScript, keys, bookingId.toString());
        return released == null ? 0 : released;
    }

    /** Atomically adds seats to the sold set and deletes holds owned by {@code bookingId}. */
    public long confirmSeats(long showtimeId, List<String> seatCodes, UUID bookingId) {
        if (seatCodes == null || seatCodes.isEmpty()) {
            return 0;
        }
        List<String> keys = new ArrayList<>(seatCodes.size() + 1);
        keys.add(soldKey(showtimeId));
        for (String code : seatCodes) {
            keys.add(holdKey(showtimeId, code));
        }
        Object[] args = new Object[seatCodes.size() + 1];
        args[0] = bookingId.toString();
        for (int i = 0; i < seatCodes.size(); i++) {
            args[i + 1] = seatCodes.get(i);
        }
        Long confirmed = redisTemplate.execute(confirmScript, keys, args);
        return confirmed == null ? 0 : confirmed;
    }

    /** Returns the merged status (SOLD > HELD > AVAILABLE) for every seat in a showtime. */
    public Map<String, SeatStatus> getSeatStatuses(long showtimeId, List<String> seatCodes) {
        ensureSoldSetLoaded(showtimeId);

        Set<String> soldMembers = redisTemplate.opsForSet().members(soldKey(showtimeId));
        Set<String> sold = soldMembers == null ? Collections.emptySet() : soldMembers;

        List<String> holdKeys = seatCodes.stream()
                .map(code -> holdKey(showtimeId, code))
                .toList();
        List<String> heldValues = holdKeys.isEmpty()
                ? Collections.emptyList()
                : redisTemplate.opsForValue().multiGet(holdKeys);

        Map<String, SeatStatus> result = new LinkedHashMap<>(seatCodes.size());
        for (int i = 0; i < seatCodes.size(); i++) {
            String code = seatCodes.get(i);
            if (sold.contains(code)) {
                result.put(code, SeatStatus.SOLD);
            } else if (heldValues != null && i < heldValues.size() && heldValues.get(i) != null) {
                result.put(code, SeatStatus.HELD);
            } else {
                result.put(code, SeatStatus.AVAILABLE);
            }
        }
        return result;
    }

    /** Rebuilds {@code seat:sold:{showtimeId}} from PostgreSQL {@code sold_seat} on Redis miss. */
    public void ensureSoldSetLoaded(long showtimeId) {
        String sKey = soldKey(showtimeId);
        if (Boolean.TRUE.equals(redisTemplate.hasKey(sKey))) {
            return;
        }
        String hKey = hydratedKey(showtimeId);
        if (Boolean.TRUE.equals(redisTemplate.hasKey(hKey))) {
            return;
        }
        List<String> soldFromDb = soldSeatRepository.findSeatCodesByShowtimeId(showtimeId);
        if (!soldFromDb.isEmpty()) {
            redisTemplate.opsForSet().add(sKey, soldFromDb.toArray(String[]::new));
        }
        redisTemplate.opsForValue().set(hKey, "1", HYDRATED_TTL);
    }

    public static String holdKey(long showtimeId, String seatCode) {
        return HOLD_KEY_PREFIX + showtimeId + ":" + seatCode;
    }

    public static String soldKey(long showtimeId) {
        return SOLD_KEY_PREFIX + showtimeId;
    }

    private static String hydratedKey(long showtimeId) {
        return SOLD_HYDRATED_PREFIX + showtimeId;
    }
}
