package com.adrdevp.ledgerflow.auth.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Intentionally omits any {@code role} field; registration always assigns {@code USER}.
 */
@Schema(description = "Registration payload. Any supplied role field is ignored; new users are always assigned USER.")
public record RegisterRequest(
        @Schema(description = "User full name", example = "María Pérez")
        @NotBlank(message = "Full name is required")
        @Size(min = 2, max = 150, message = "Full name must be between 2 and 150 characters")
        String fullName,

        @Schema(description = "Unique email address", example = "maria.perez@example.com")
        @NotBlank(message = "Email is required")
        @Email(message = "Email must be valid")
        @Size(max = 255, message = "Email must not exceed 255 characters")
        String email,

        @Schema(description = "Strong password (min 8 chars, upper, lower, digit, special char)", example = "Str0ng!Pass2026")
        @NotBlank(message = "Password is required")
        @Size(min = 8, max = 128, message = "Password must be between 8 and 128 characters")
        @Pattern(
                regexp = "^(?=.*[a-z])(?=.*[A-Z])(?=.*\\d)(?=.*[^A-Za-z\\d]).+$",
                message = "Password must contain uppercase, lowercase, digit, and special character"
        )
        String password
) {
}
