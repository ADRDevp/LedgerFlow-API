package com.adrdevp.ledgerflow.health;

import com.adrdevp.ledgerflow.config.LedgerFlowProperties;
import java.sql.Connection;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.sql.DataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

@Service
public class HealthCheckService {

    private static final Logger log = LoggerFactory.getLogger(HealthCheckService.class);

    public static final String STATUS_UP = "UP";
    public static final String STATUS_DEGRADED = "DEGRADED";
    public static final String STATUS_DOWN = "DOWN";
    public static final String STATUS_FALLBACK_ONLY = "FALLBACK_ONLY";

    private final DataSource dataSource;
    private final JdbcTemplate jdbcTemplate;
    private final ObjectProvider<RedisConnectionFactory> redisConnectionFactoryProvider;
    private final RestClient fxRestClient;
    private final LedgerFlowProperties properties;

    public HealthCheckService(
            DataSource dataSource,
            JdbcTemplate jdbcTemplate,
            ObjectProvider<RedisConnectionFactory> redisConnectionFactoryProvider,
            @Qualifier("fxRestClient") RestClient fxRestClient,
            LedgerFlowProperties properties
    ) {
        this.dataSource = dataSource;
        this.jdbcTemplate = jdbcTemplate;
        this.redisConnectionFactoryProvider = redisConnectionFactoryProvider;
        this.fxRestClient = fxRestClient;
        this.properties = properties;
    }

    public SystemHealthResponse checkHealth() {
        ComponentHealthStatus postgresStatus = checkPostgres();
        ComponentHealthStatus redisStatus = checkRedis();
        ComponentHealthStatus fxStatus = checkFx();

        Map<String, ComponentHealthStatus> components = new LinkedHashMap<>();
        components.put("postgresql", postgresStatus);
        components.put("redis", redisStatus);
        components.put("fx", fxStatus);

        String overall = determineOverallStatus(postgresStatus, redisStatus, fxStatus);
        return new SystemHealthResponse(overall, Instant.now(), components);
    }

    private String determineOverallStatus(
            ComponentHealthStatus postgres,
            ComponentHealthStatus redis,
            ComponentHealthStatus fx
    ) {
        if (STATUS_DOWN.equals(postgres.status())) {
            return STATUS_DOWN;
        }
        boolean redisHealthy = STATUS_UP.equals(redis.status());
        boolean fxOperational = STATUS_UP.equals(fx.status()) || STATUS_FALLBACK_ONLY.equals(fx.status());
        return (redisHealthy && fxOperational) ? STATUS_UP : STATUS_DEGRADED;
    }

    private ComponentHealthStatus checkPostgres() {
        long start = System.nanoTime();
        Map<String, Object> details = new LinkedHashMap<>();
        try {
            Integer result = jdbcTemplate.queryForObject("SELECT 1", Integer.class);
            long latencyMs = elapsedMs(start);
            details.put("latencyMs", latencyMs);
            try (Connection connection = dataSource.getConnection()) {
                details.put("database", connection.getMetaData().getDatabaseProductName());
            }
            if (result != null && result == 1) {
                return new ComponentHealthStatus(STATUS_UP, details);
            }
            details.put("error", "Unexpected ping result: " + result);
            return new ComponentHealthStatus(STATUS_DOWN, details);
        } catch (Exception ex) {
            details.put("latencyMs", elapsedMs(start));
            details.put("error", safeMessage(ex));
            log.warn("PostgreSQL health check failed: {}", safeMessage(ex));
            return new ComponentHealthStatus(STATUS_DOWN, details);
        }
    }

    private ComponentHealthStatus checkRedis() {
        long start = System.nanoTime();
        Map<String, Object> details = new LinkedHashMap<>();
        RedisConnectionFactory factory = redisConnectionFactoryProvider.getIfAvailable();
        if (factory == null) {
            details.put("error", "RedisConnectionFactory bean is not configured");
            return new ComponentHealthStatus(STATUS_DOWN, details);
        }
        try (RedisConnection connection = factory.getConnection()) {
            String ping = connection.ping();
            details.put("latencyMs", elapsedMs(start));
            details.put("response", ping);
            boolean up = "PONG".equalsIgnoreCase(ping);
            return new ComponentHealthStatus(up ? STATUS_UP : STATUS_DOWN, details);
        } catch (Exception ex) {
            details.put("latencyMs", elapsedMs(start));
            details.put("error", safeMessage(ex));
            log.warn("Redis health check failed: {}", safeMessage(ex));
            return new ComponentHealthStatus(STATUS_DOWN, details);
        }
    }

    private ComponentHealthStatus checkFx() {
        Map<String, Object> details = new LinkedHashMap<>();
        int fallbackCount = countFallbackRates();
        details.put("fallbackRatesAvailable", fallbackCount);

        boolean syncEnabled = properties.fx() != null && properties.fx().syncEnabled();
        String baseUrl = properties.fx() != null ? properties.fx().apiBaseUrl() : null;
        details.put("syncEnabled", syncEnabled);

        if (!syncEnabled) {
            return new ComponentHealthStatus(STATUS_FALLBACK_ONLY, details);
        }

        if (baseUrl == null || baseUrl.isBlank()) {
            details.put("error", "FX API base URL is not configured");
            return new ComponentHealthStatus(STATUS_DEGRADED, details);
        }

        long start = System.nanoTime();
        try {
            String probePath = baseUrl.trim().replaceAll("/+$", "").endsWith("/latest")
                    ? "/USD"
                    : "/latest/USD";
            ResponseEntity<Void> response = fxRestClient.get()
                    .uri(probePath)
                    .retrieve()
                    .toBodilessEntity();
            details.put("latencyMs", elapsedMs(start));
            details.put("httpStatus", response.getStatusCode().value());
            boolean ok = response.getStatusCode().is2xxSuccessful();
            return new ComponentHealthStatus(ok ? STATUS_UP : STATUS_DEGRADED, details);
        } catch (Exception ex) {
            details.put("latencyMs", elapsedMs(start));
            details.put("error", safeMessage(ex));
            log.warn("FX connectivity check degraded (fallback rates available={}): {}",
                    fallbackCount, safeMessage(ex));
            return new ComponentHealthStatus(STATUS_DEGRADED, details);
        }
    }

    private int countFallbackRates() {
        try {
            Integer count = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM exchange_rates WHERE source = 'SEED_FALLBACK'",
                    Integer.class
            );
            return count != null ? count : 0;
        } catch (Exception ex) {
            return 0;
        }
    }

    private long elapsedMs(long startNanos) {
        return (System.nanoTime() - startNanos) / 1_000_000L;
    }

    private String safeMessage(Exception ex) {
        String message = ex.getMessage();
        return (message == null || message.isBlank()) ? ex.getClass().getSimpleName() : message;
    }
}
