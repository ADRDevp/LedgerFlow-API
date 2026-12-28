package com.adrdevp.ledgerflow.security;

import com.adrdevp.ledgerflow.config.LedgerFlowProperties;
import com.adrdevp.ledgerflow.user.Role;
import com.adrdevp.ledgerflow.user.User;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;
import javax.crypto.SecretKey;
import org.springframework.stereotype.Service;

@Service
public class JwtService {

    private static final int MIN_SECRET_BYTES = 32;

    private final SecretKey secretKey;
    private final Duration accessTokenTtl;

    public JwtService(LedgerFlowProperties properties) {
        String secret = properties.jwt() != null ? properties.jwt().secret() : null;
        if (secret == null || secret.getBytes(StandardCharsets.UTF_8).length < MIN_SECRET_BYTES) {
            throw new IllegalStateException("JWT secret must be at least 32 bytes (256 bits) long for HS256");
        }
        this.secretKey = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        int expMinutes = properties.jwt().accessExpMinutes() > 0 ? properties.jwt().accessExpMinutes() : 30;
        this.accessTokenTtl = Duration.ofMinutes(expMinutes);
    }

    public record JwtClaims(UUID userId, String email, Role role) {
    }

    public String generateAccessToken(User user) {
        Instant now = Instant.now();
        Instant expiresAt = now.plus(accessTokenTtl);

        return Jwts.builder()
                .id(UUID.randomUUID().toString())
                .subject(user.getId().toString())
                .claim("email", user.getEmail())
                .claim("role", user.getRole().name())
                .issuedAt(Date.from(now))
                .expiration(Date.from(expiresAt))
                .signWith(secretKey, Jwts.SIG.HS256)
                .compact();
    }

    public JwtClaims parseAndValidate(String token) {
        Claims claims = Jwts.parser()
                .verifyWith(secretKey)
                .build()
                .parseSignedClaims(token)
                .getPayload();

        String subject = claims.getSubject();
        String email = claims.get("email", String.class);
        String roleClaim = claims.get("role", String.class);

        if (subject == null || email == null || roleClaim == null) {
            throw new JwtException("Missing required claims in access token");
        }

        UUID userId = UUID.fromString(subject);
        Role role = Role.valueOf(roleClaim);
        return new JwtClaims(userId, email, role);
    }

    public long getAccessTokenTtlSeconds() {
        return accessTokenTtl.toSeconds();
    }
}
