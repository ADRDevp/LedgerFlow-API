package com.adrdevp.ledgerflow.security;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

/**
 * Fixed-window (60s) rate limiter backed by Redis with automatic in-memory fallback
 * when Redis is temporarily unavailable.
 */
@Service
public class RateLimiterService {

    private static final Logger log = LoggerFactory.getLogger(RateLimiterService.class);
    private static final long WINDOW_SECONDS = 60L;
    private static final Duration REDIS_KEY_TTL = Duration.ofSeconds(65);
    private static final int PRUNE_THRESHOLD = 1000;

    private final ObjectProvider<StringRedisTemplate> redisTemplateProvider;
    private final ConcurrentHashMap<String, AtomicInteger> localBuckets = new ConcurrentHashMap<>();

    public RateLimiterService(ObjectProvider<StringRedisTemplate> redisTemplateProvider) {
        this.redisTemplateProvider = redisTemplateProvider;
    }

    public record RateLimitDecision(boolean allowed, int limit, int remaining, long retryAfterSeconds) {
    }

    public RateLimitDecision check(String bucketKey, int limit) {
        long nowEpochSeconds = Instant.now().getEpochSecond();
        long epochMinute = nowEpochSeconds / WINDOW_SECONDS;
        long retryAfter = Math.max(1L, WINDOW_SECONDS - (nowEpochSeconds % WINDOW_SECONDS));
        String windowedKey = bucketKey + ":" + epochMinute;

        long count = incrementRedisOrFallback(windowedKey, epochMinute);
        boolean allowed = count <= limit;
        int remaining = (int) Math.max(0L, limit - count);
        return new RateLimitDecision(allowed, limit, remaining, allowed ? 0L : retryAfter);
    }

    private long incrementRedisOrFallback(String windowedKey, long currentEpochMinute) {
        StringRedisTemplate redisTemplate = redisTemplateProvider.getIfAvailable();
        if (redisTemplate != null) {
            try {
                Long count = redisTemplate.opsForValue().increment(windowedKey);
                if (count != null) {
                    if (count == 1L) {
                        redisTemplate.expire(windowedKey, REDIS_KEY_TTL);
                    }
                    return count;
                }
            } catch (Exception ex) {
                log.warn("Redis unavailable for rate limiting on {}; using in-memory fallback: {}",
                        windowedKey, safeMessage(ex));
            }
        }
        return incrementLocal(windowedKey, currentEpochMinute);
    }

    private long incrementLocal(String windowedKey, long currentEpochMinute) {
        if (localBuckets.size() > PRUNE_THRESHOLD) {
            String previousSuffix = ":" + (currentEpochMinute - 1);
            String currentSuffix = ":" + currentEpochMinute;
            localBuckets.keySet().removeIf(k -> !k.endsWith(currentSuffix) && !k.endsWith(previousSuffix));
        }
        return localBuckets.computeIfAbsent(windowedKey, ignored -> new AtomicInteger(0)).incrementAndGet();
    }

    private String safeMessage(Exception ex) {
        String msg = ex.getMessage();
        return (msg == null || msg.isBlank()) ? ex.getClass().getSimpleName() : msg;
    }
}
