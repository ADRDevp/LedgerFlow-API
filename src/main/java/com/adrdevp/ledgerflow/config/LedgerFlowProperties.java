package com.adrdevp.ledgerflow.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "ledgerflow")
public record LedgerFlowProperties(
        Jwt jwt,
        Fx fx,
        Redis redis,
        RateLimit rateLimit,
        Webhook webhook,
        Admin admin,
        Sandbox sandbox,
        DevDemo devDemo,
        Cors cors
) {

    public record Jwt(
            String secret,
            int accessExpMinutes,
            int refreshExpDays
    ) {
    }

    public record Fx(
            String apiBaseUrl,
            boolean syncEnabled,
            int cacheTtlMinutes,
            int connectTimeoutMs,
            int readTimeoutMs
    ) {
    }

    public record Redis(
            String url,
            long timeoutMs
    ) {
    }

    public record RateLimit(
            boolean enabled,
            int authRequestsPerMinute,
            int generalRequestsPerMinute
    ) {
    }

    public record Webhook(
            String encryptionKey,
            boolean allowLocalhost,
            int maxAttempts,
            long retryBaseDelaySeconds,
            long retryPollMs
    ) {
    }

    public record Admin(
            String email,
            String password
    ) {
    }

    public record Sandbox(
            boolean selfDepositEnabled
    ) {
    }

    public record DevDemo(
            boolean enabled,
            String email,
            String password
    ) {
    }

    public record Cors(
            String allowedOrigins
    ) {
    }
}
