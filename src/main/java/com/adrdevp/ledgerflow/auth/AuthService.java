package com.adrdevp.ledgerflow.auth;

import com.adrdevp.ledgerflow.audit.AuditService;
import com.adrdevp.ledgerflow.auth.dto.AuthTokenResponse;
import com.adrdevp.ledgerflow.auth.dto.LoginRequest;
import com.adrdevp.ledgerflow.auth.dto.LogoutRequest;
import com.adrdevp.ledgerflow.auth.dto.RefreshTokenRequest;
import com.adrdevp.ledgerflow.auth.dto.RegisterRequest;
import com.adrdevp.ledgerflow.auth.dto.UserProfileResponse;
import com.adrdevp.ledgerflow.common.HashUtils;
import com.adrdevp.ledgerflow.common.exception.DuplicateResourceException;
import com.adrdevp.ledgerflow.common.exception.InvalidCredentialsException;
import com.adrdevp.ledgerflow.common.exception.InvalidTokenException;
import com.adrdevp.ledgerflow.common.exception.ResourceNotFoundException;
import com.adrdevp.ledgerflow.config.LedgerFlowProperties;
import com.adrdevp.ledgerflow.security.JwtService;
import com.adrdevp.ledgerflow.user.Role;
import com.adrdevp.ledgerflow.user.User;
import com.adrdevp.ledgerflow.user.UserRepository;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthService {

    private static final int REFRESH_TOKEN_BYTES = 32;
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final UserRepository userRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final AuditService auditService;
    private final Duration refreshTokenTtl;

    public AuthService(
            UserRepository userRepository,
            RefreshTokenRepository refreshTokenRepository,
            PasswordEncoder passwordEncoder,
            JwtService jwtService,
            AuditService auditService,
            LedgerFlowProperties properties
    ) {
        this.userRepository = userRepository;
        this.refreshTokenRepository = refreshTokenRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.auditService = auditService;
        int expDays = (properties.jwt() != null && properties.jwt().refreshExpDays() > 0)
                ? properties.jwt().refreshExpDays()
                : 7;
        this.refreshTokenTtl = Duration.ofDays(expDays);
    }

    @Transactional
    public UserProfileResponse register(RegisterRequest request, String ipAddress) {
        String normalizedEmail = request.email().trim().toLowerCase(Locale.ROOT);
        if (userRepository.existsByEmailIgnoreCase(normalizedEmail)) {
            throw new DuplicateResourceException("An account with this email already exists");
        }

        User user = new User(
                UUID.randomUUID(),
                request.fullName().trim(),
                normalizedEmail,
                passwordEncoder.encode(request.password()),
                Role.USER,
                true,
                Instant.now()
        );
        user = userRepository.save(user);

        auditService.record(
                user.getId(),
                "USER_REGISTERED",
                "USER",
                user.getId().toString(),
                Map.of("email", user.getEmail(), "role", user.getRole().name()),
                ipAddress
        );
        return UserProfileResponse.from(user);
    }

    @Transactional
    public AuthTokenResponse login(LoginRequest request, String ipAddress) {
        String normalizedEmail = request.email().trim().toLowerCase(Locale.ROOT);
        User user = userRepository.findByEmailIgnoreCase(normalizedEmail)
                .filter(User::isEnabled)
                .orElseThrow(() -> new InvalidCredentialsException("Invalid email or password"));

        if (!passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            throw new InvalidCredentialsException("Invalid email or password");
        }

        AuthTokenResponse response = issueTokenPair(user);
        auditService.record(
                user.getId(),
                "USER_LOGIN",
                "USER",
                user.getId().toString(),
                Map.of("email", user.getEmail()),
                ipAddress
        );
        return response;
    }

    @Transactional(noRollbackFor = InvalidTokenException.class)
    public AuthTokenResponse refresh(RefreshTokenRequest request, String ipAddress) {
        String tokenHash = HashUtils.sha256Hex(request.refreshToken().trim());
        RefreshToken existing = refreshTokenRepository.findByTokenHash(tokenHash)
                .orElseThrow(() -> new InvalidTokenException("Refresh token is invalid or unrecognized"));

        if (existing.isRevoked()) {
            // Reuse detection: revoke all active sessions for this user
            refreshTokenRepository.revokeAllActiveByUserId(existing.getUser().getId());
            auditService.record(
                    existing.getUser().getId(),
                    "REFRESH_TOKEN_REUSE_DETECTED",
                    "USER",
                    existing.getUser().getId().toString(),
                    Map.of("revokedTokenId", existing.getId().toString()),
                    ipAddress
            );
            throw new InvalidTokenException("Refresh token has already been revoked");
        }

        if (existing.getExpiresAt().isBefore(Instant.now())) {
            existing.setRevoked(true);
            refreshTokenRepository.save(existing);
            throw new InvalidTokenException("Refresh token has expired");
        }

        User user = existing.getUser();
        if (!user.isEnabled()) {
            existing.setRevoked(true);
            refreshTokenRepository.save(existing);
            throw new InvalidTokenException("User account is disabled");
        }

        existing.setRevoked(true);
        refreshTokenRepository.save(existing);

        AuthTokenResponse response = issueTokenPair(user);
        auditService.record(
                user.getId(),
                "TOKEN_REFRESHED",
                "USER",
                user.getId().toString(),
                Map.of("revokedTokenId", existing.getId().toString()),
                ipAddress
        );
        return response;
    }

    @Transactional
    public void logout(LogoutRequest request, String ipAddress) {
        String tokenHash = HashUtils.sha256Hex(request.refreshToken().trim());
        refreshTokenRepository.findByTokenHash(tokenHash).ifPresent(token -> {
            if (!token.isRevoked()) {
                token.setRevoked(true);
                refreshTokenRepository.save(token);
                auditService.record(
                        token.getUser().getId(),
                        "USER_LOGOUT",
                        "USER",
                        token.getUser().getId().toString(),
                        Map.of("revokedTokenId", token.getId().toString()),
                        ipAddress
                );
            }
        });
    }

    @Transactional(readOnly = true)
    public UserProfileResponse me(UUID userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        return UserProfileResponse.from(user);
    }

    private AuthTokenResponse issueTokenPair(User user) {
        String accessToken = jwtService.generateAccessToken(user);
        String rawRefreshToken = generateRawRefreshToken();
        Instant now = Instant.now();

        RefreshToken refreshToken = new RefreshToken(
                UUID.randomUUID(),
                user,
                HashUtils.sha256Hex(rawRefreshToken),
                now.plus(refreshTokenTtl),
                false,
                now
        );
        refreshTokenRepository.save(refreshToken);

        return new AuthTokenResponse(
                accessToken,
                "Bearer",
                jwtService.getAccessTokenTtlSeconds(),
                rawRefreshToken,
                UserProfileResponse.from(user)
        );
    }

    private String generateRawRefreshToken() {
        byte[] bytes = new byte[REFRESH_TOKEN_BYTES];
        SECURE_RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
