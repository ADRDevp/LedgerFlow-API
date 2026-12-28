package com.adrdevp.ledgerflow.config;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * Normalizes Redis connection URLs for both local instances ({@code redis://}) and
 * Upstash Redis Cloud TLS endpoints (automatically upgrading {@code redis://*.upstash.io}
 * to {@code rediss://}).
 */
public final class RedisUrlNormalizer {

    private static final int DEFAULT_REDIS_PORT = 6379;

    private RedisUrlNormalizer() {
    }

    public record ParsedRedisUrl(
            String normalizedUrl,
            String host,
            int port,
            String username,
            String password,
            int database,
            boolean ssl
    ) {
    }

    public static ParsedRedisUrl parse(String rawUrl) {
        if (rawUrl == null || rawUrl.isBlank()) {
            throw new IllegalArgumentException("REDIS_URL must not be blank");
        }

        String trimmed = rawUrl.trim();
        String lower = trimmed.toLowerCase(Locale.ROOT);
        if (lower.startsWith("redis://") && lower.contains(".upstash.io")) {
            trimmed = "rediss://" + trimmed.substring("redis://".length());
        }

        URI uri;
        try {
            uri = URI.create(trimmed);
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("Invalid REDIS_URL format", ex);
        }

        String scheme = uri.getScheme();
        if (scheme == null || (!"redis".equalsIgnoreCase(scheme) && !"rediss".equalsIgnoreCase(scheme))) {
            throw new IllegalArgumentException("Unsupported Redis URL scheme. Expected redis:// or rediss://");
        }

        String host = uri.getHost();
        if (host == null || host.isBlank()) {
            throw new IllegalArgumentException("REDIS_URL must include a host");
        }

        int port = uri.getPort() > 0 ? uri.getPort() : DEFAULT_REDIS_PORT;
        boolean ssl = "rediss".equalsIgnoreCase(scheme);

        String username = null;
        String password = null;
        String rawUserInfo = uri.getRawUserInfo();
        if (rawUserInfo != null && !rawUserInfo.isBlank()) {
            String[] parts = rawUserInfo.split(":", 2);
            if (parts.length == 2) {
                username = parts[0].isBlank() ? null : decode(parts[0]);
                password = decode(parts[1]);
            } else {
                password = decode(parts[0]);
            }
        }

        int database = parseDatabase(uri.getPath());
        return new ParsedRedisUrl(trimmed, host, port, username, password, database, ssl);
    }

    private static int parseDatabase(String path) {
        if (path == null || path.isBlank() || "/".equals(path)) {
            return 0;
        }
        String rawDb = path.startsWith("/") ? path.substring(1) : path;
        if (rawDb.isBlank()) {
            return 0;
        }
        try {
            int db = Integer.parseInt(rawDb);
            return Math.max(db, 0);
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("Invalid Redis database index in URL path: " + path, ex);
        }
    }

    private static String decode(String value) {
        return URLDecoder.decode(value, StandardCharsets.UTF_8);
    }
}
