package com.adrdevp.ledgerflow.auth.dto;

public record AuthTokenResponse(
        String accessToken,
        String tokenType,
        long expiresInSeconds,
        String refreshToken,
        UserProfileResponse user
) {
}
