package com.adrdevp.ledgerflow.auth.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;

@Schema(description = "Logout payload to revoke a refresh token")
public record LogoutRequest(
        @Schema(description = "Opaque refresh token to revoke", example = "dGhpcy1pcy1hLXJlZnJlc2gtdG9rZW4")
        @NotBlank(message = "Refresh token is required")
        String refreshToken
) {
}
