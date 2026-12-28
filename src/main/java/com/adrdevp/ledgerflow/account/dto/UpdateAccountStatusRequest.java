package com.adrdevp.ledgerflow.account.dto;

import com.adrdevp.ledgerflow.account.AccountStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

@Schema(description = "ADMIN request to freeze, reactivate, or close an account")
public record UpdateAccountStatusRequest(
        @Schema(description = "Target account status", example = "FROZEN")
        @NotNull(message = "Account status is required")
        AccountStatus status,

        @Schema(description = "Audit reason for the status change", example = "Compliance review")
        @Size(max = 255, message = "Reason must not exceed 255 characters")
        String reason
) {
}
