package com.adrdevp.ledgerflow.fx;

import com.adrdevp.ledgerflow.account.CurrencyCode;
import com.adrdevp.ledgerflow.config.LedgerFlowProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

/**
 * Redis-backed cache for FX quotes ({@code fx:<BASE>:<QUOTE>}) with graceful degradation:
 * any Redis connectivity failure is logged as WARN and transparently bypassed.
 */
@Service
public class FxCacheService {

    private static final Logger log = LoggerFactory.getLogger(FxCacheService.class);

    private final ObjectProvider<StringRedisTemplate> redisTemplateProvider;
    private final ObjectMapper objectMapper;
    private final Duration cacheTtl;

    public FxCacheService(
            ObjectProvider<StringRedisTemplate> redisTemplateProvider,
            ObjectMapper objectMapper,
            LedgerFlowProperties properties
    ) {
        this.redisTemplateProvider = redisTemplateProvider;
        this.objectMapper = objectMapper;
        int ttlMinutes = (properties.fx() != null && properties.fx().cacheTtlMinutes() > 0)
                ? properties.fx().cacheTtlMinutes()
                : 30;
        this.cacheTtl = Duration.ofMinutes(ttlMinutes);
    }

    public record CachedFxRate(BigDecimal rate, String source, Instant fetchedAt) {
    }

    public Optional<CachedFxRate> get(CurrencyCode base, CurrencyCode quote) {
        StringRedisTemplate redisTemplate = redisTemplateProvider.getIfAvailable();
        if (redisTemplate == null) {
            return Optional.empty();
        }
        String key = cacheKey(base, quote);
        try {
            String raw = redisTemplate.opsForValue().get(key);
            if (raw == null || raw.isBlank()) {
                return Optional.empty();
            }
            return Optional.of(objectMapper.readValue(raw, CachedFxRate.class));
        } catch (Exception ex) {
            log.warn("Redis unavailable while reading FX cache key {}: {}", key, safeMessage(ex));
            return Optional.empty();
        }
    }

    public void put(CurrencyCode base, CurrencyCode quote, BigDecimal rate, String source, Instant fetchedAt) {
        StringRedisTemplate redisTemplate = redisTemplateProvider.getIfAvailable();
        if (redisTemplate == null) {
            return;
        }
        String key = cacheKey(base, quote);
        try {
            String json = objectMapper.writeValueAsString(new CachedFxRate(rate, source, fetchedAt));
            redisTemplate.opsForValue().set(key, json, cacheTtl);
        } catch (Exception ex) {
            log.warn("Redis unavailable while writing FX cache key {}: {}", key, safeMessage(ex));
        }
    }

    public static String cacheKey(CurrencyCode base, CurrencyCode quote) {
        return "fx:" + base.name() + ":" + quote.name();
    }

    private String safeMessage(Exception ex) {
        String msg = ex.getMessage();
        return (msg == null || msg.isBlank()) ? ex.getClass().getSimpleName() : msg;
    }
}
