package com.adrdevp.ledgerflow.transaction.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Size;

@Schema(description = "ADMIN reversal request creating compensating append-only ledger entries (requires Idempotency-Key header)")
public record ReverseTransactionRequest(
        @Schema(description = "Reason for reversing the transaction", example = "Duplicate settlement")
        @Size(max = 500, message = "Reason must not exceed 500 characters")
        String reason
) {
}
