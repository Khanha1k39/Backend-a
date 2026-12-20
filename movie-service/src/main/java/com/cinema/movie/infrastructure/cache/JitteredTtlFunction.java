package com.cinema.movie.infrastructure.cache;

import org.springframework.data.redis.cache.RedisCacheWriter;
import org.springframework.lang.Nullable;

import java.time.Duration;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Dynamic per-entry Redis TTL strategy providing:
 * <ul>
 *   <li><b>Cache avalanche protection</b>: adds random jitter around {@code baseTtl} so entries expire staggered.</li>
 *   <li><b>Cache penetration protection</b>: stores negative {@link MovieCacheEntry#notFound()} markers with
 *       a short {@code notFoundTtl} instead of the full catalog TTL.</li>
 * </ul>
 */
public class JitteredTtlFunction implements RedisCacheWriter.TtlFunction {

    private final Duration baseTtl;
    private final Duration notFoundTtl;
    private final double jitterRatio;

    public JitteredTtlFunction(Duration baseTtl, Duration notFoundTtl, double jitterRatio) {
        this.baseTtl = baseTtl;
        this.notFoundTtl = notFoundTtl;
        this.jitterRatio = Math.max(0.0, Math.min(0.9, jitterRatio));
    }

    @Override
    public Duration getTimeToLive(Object key, @Nullable Object value) {
        Duration target = (value instanceof MovieCacheEntry entry && !entry.found())
                ? notFoundTtl
                : baseTtl;
        return applyJitter(target, jitterRatio);
    }

    static Duration applyJitter(Duration base, double ratio) {
        if (base == null || base.isZero() || base.isNegative() || ratio <= 0.0) {
            return base != null ? base : Duration.ZERO;
        }
        long baseMillis = base.toMillis();
        long maxDelta = Math.max(1L, Math.round(baseMillis * ratio));
        long offset = ThreadLocalRandom.current().nextLong(-maxDelta, maxDelta + 1);
        return Duration.ofMillis(Math.max(1000L, baseMillis + offset));
    }
}
