package com.adrdevp.ledgerflow.transaction.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.UUID;

@Schema(description = "Deposit request (requires Idempotency-Key header)")
public record DepositRequest(
        @Schema(description = "Destination account UUID", example = "b4b1e630-5a8b-4a39-9d51-1e1f3d210001")
        @NotNull(message = "Account ID is required")
        UUID accountId,

        @Schema(description = "Deposit amount in account currency", example = "500.00")
        @NotNull(message = "Amount is required")
        @DecimalMin(value = "0.01", message = "Amount must be at least 0.01")
        @Digits(integer = 15, fraction = 2, message = "Amount must have at most 15 integer digits and 2 decimals")
        BigDecimal amount,

        @Schema(description = "Optional memo", example = "Initial sandbox funding")
        @Size(max = 500, message = "Description must not exceed 500 characters")
        String description
) {
}
