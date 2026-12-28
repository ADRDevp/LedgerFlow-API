package com.adrdevp.ledgerflow.transaction.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.UUID;

@Schema(description = "Same-currency TRANSFER or cross-currency FX_TRANSFER request (requires Idempotency-Key header)")
public record TransferRequest(
        @Schema(description = "Source account UUID", example = "b4b1e630-5a8b-4a39-9d51-1e1f3d210001")
        @NotNull(message = "Source account ID is required")
        UUID sourceAccountId,

        @Schema(description = "Target account UUID", example = "f1e2d3c4-5b6a-4789-8012-3456789abcde")
        @NotNull(message = "Target account ID is required")
        UUID targetAccountId,

        @Schema(description = "Transfer amount in the source account currency", example = "150.25")
        @NotNull(message = "Amount is required")
        @DecimalMin(value = "0.01", message = "Amount must be at least 0.01")
        @Digits(integer = 15, fraction = 2, message = "Amount must have at most 15 integer digits and 2 decimals")
        BigDecimal amount,

        @Schema(description = "Optional transfer description", example = "Invoice #2026-041")
        @Size(max = 500, message = "Description must not exceed 500 characters")
        String description
) {
}
