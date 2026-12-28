package com.adrdevp.ledgerflow.account.dto;

import com.adrdevp.ledgerflow.account.CurrencyCode;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;

@Schema(description = "Request to open a new multi-currency account")
public record CreateAccountRequest(
        @Schema(description = "ISO-4217 supported account currency", example = "USD")
        @NotNull(message = "Currency is required (USD, EUR, or DOP)")
        CurrencyCode currency
) {
}
