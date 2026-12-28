package com.adrdevp.ledgerflow.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "ledgerflow")
public record LedgerFlowProperties(
        Jwt jwt,
        Fx fx,
        Admin admin,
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
            boolean syncEnabled
    ) {
    }

    public record Admin(
            String email,
            String password
    ) {
    }

    public record Cors(
            String clientOrigin
    ) {
    }
}
