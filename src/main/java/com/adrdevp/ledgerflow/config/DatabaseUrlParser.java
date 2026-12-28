package com.adrdevp.ledgerflow.config;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * Converts PostgreSQL connection URIs (for example Neon's {@code postgresql://...} format)
 * into JDBC URLs and extracted credentials suitable for Spring Boot DataSource configuration.
 */
public final class DatabaseUrlParser {

    private DatabaseUrlParser() {
    }

    public record ParsedDatabaseUrl(String jdbcUrl, String username, String password) {
    }

    public static boolean isPostgresUri(String rawUrl) {
        if (rawUrl == null || rawUrl.isBlank()) {
            return false;
        }
        String normalized = rawUrl.trim().toLowerCase(Locale.ROOT);
        return normalized.startsWith("postgresql://") || normalized.startsWith("postgres://");
    }

    public static ParsedDatabaseUrl parse(String rawUrl) {
        if (rawUrl == null || rawUrl.isBlank()) {
            throw new IllegalArgumentException("Database URL must not be blank");
        }

        String trimmed = rawUrl.trim();
        if (trimmed.toLowerCase(Locale.ROOT).startsWith("jdbc:postgresql://")) {
            return new ParsedDatabaseUrl(trimmed, null, null);
        }

        if (!isPostgresUri(trimmed)) {
            throw new IllegalArgumentException(
                    "Unsupported database URL scheme. Expected postgresql://, postgres://, or jdbc:postgresql://"
            );
        }

        URI uri;
        try {
            uri = URI.create(trimmed);
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("Invalid database URI format", ex);
        }

        String host = uri.getHost();
        if (host == null || host.isBlank()) {
            throw new IllegalArgumentException("Database URI must include a host");
        }

        String path = uri.getPath();
        if (path == null || path.isBlank() || "/".equals(path)) {
            throw new IllegalArgumentException("Database URI must include a database name");
        }

        StringBuilder jdbc = new StringBuilder("jdbc:postgresql://").append(host);
        if (uri.getPort() > 0) {
            jdbc.append(':').append(uri.getPort());
        }
        jdbc.append(path);
        if (uri.getRawQuery() != null && !uri.getRawQuery().isBlank()) {
            jdbc.append('?').append(uri.getRawQuery());
        }

        String username = null;
        String password = null;
        String rawUserInfo = uri.getRawUserInfo();
        if (rawUserInfo != null && !rawUserInfo.isBlank()) {
            String[] parts = rawUserInfo.split(":", 2);
            username = decode(parts[0]);
            if (parts.length == 2) {
                password = decode(parts[1]);
            }
        }

        return new ParsedDatabaseUrl(jdbc.toString(), username, password);
    }

    private static String decode(String value) {
        return URLDecoder.decode(value, StandardCharsets.UTF_8);
    }
}
