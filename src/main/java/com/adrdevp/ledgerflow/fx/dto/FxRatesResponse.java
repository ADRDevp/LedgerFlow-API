package com.adrdevp.ledgerflow.fx.dto;

import com.adrdevp.ledgerflow.account.CurrencyCode;
import java.util.List;

public record FxRatesResponse(
        CurrencyCode base,
        List<FxQuoteResponse> rates
) {
}
