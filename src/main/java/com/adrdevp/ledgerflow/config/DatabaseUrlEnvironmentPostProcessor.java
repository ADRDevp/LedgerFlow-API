package com.adrdevp.ledgerflow.config;

import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.env.EnvironmentPostProcessor;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

/**
 * Allows LedgerFlow API to accept either explicit JDBC variables ({@code DB_JDBC_URL},
 * {@code DB_USER}, {@code DB_PASSWORD}) or a standard {@code postgresql://...} URI
 * ({@code DATABASE_URL}, such as Neon connection strings) at startup.
 */
public class DatabaseUrlEnvironmentPostProcessor implements EnvironmentPostProcessor, Ordered {

    static final String PROPERTY_SOURCE_NAME = "ledgerflowDatabaseUrl";

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        String dbJdbcUrl = environment.getProperty("DB_JDBC_URL");
        String databaseUrl = environment.getProperty("DATABASE_URL");
        String dbUser = environment.getProperty("DB_USER");
        String dbPassword = environment.getProperty("DB_PASSWORD");

        Map<String, Object> overrides = new LinkedHashMap<>();

        if (isPresent(dbJdbcUrl)) {
            if (DatabaseUrlParser.isPostgresUri(dbJdbcUrl)) {
                applyParsedUrl(overrides, DatabaseUrlParser.parse(dbJdbcUrl), dbUser, dbPassword);
            }
        } else if (isPresent(databaseUrl)) {
            applyParsedUrl(overrides, DatabaseUrlParser.parse(databaseUrl), dbUser, dbPassword);
        }

        if (!overrides.isEmpty()) {
            environment.getPropertySources().addFirst(new MapPropertySource(PROPERTY_SOURCE_NAME, overrides));
        }
    }

    private void applyParsedUrl(
            Map<String, Object> overrides,
            DatabaseUrlParser.ParsedDatabaseUrl parsed,
            String explicitUser,
            String explicitPassword
    ) {
        overrides.put("spring.datasource.url", parsed.jdbcUrl());
        if (!isPresent(explicitUser) && isPresent(parsed.username())) {
            overrides.put("spring.datasource.username", parsed.username());
        }
        if (!isPresent(explicitPassword) && parsed.password() != null) {
            overrides.put("spring.datasource.password", parsed.password());
        }
    }

    private boolean isPresent(String value) {
        return value != null && !value.isBlank();
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE + 20;
    }
}
