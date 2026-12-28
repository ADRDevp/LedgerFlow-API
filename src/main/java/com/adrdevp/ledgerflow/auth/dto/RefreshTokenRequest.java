package com.adrdevp.ledgerflow.auth.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;

@Schema(description = "Refresh token rotation payload")
public record RefreshTokenRequest(
        @Schema(description = "Active opaque refresh token previously issued on login or refresh", example = "dGhpcy1pcy1hLXJlZnJlc2gtdG9rZW4")
        @NotBlank(message = "Refresh token is required")
        String refreshToken
) {
}
