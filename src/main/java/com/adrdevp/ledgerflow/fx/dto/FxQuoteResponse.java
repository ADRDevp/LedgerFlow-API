package com.adrdevp.ledgerflow.fx.dto;

import com.adrdevp.ledgerflow.account.CurrencyCode;
import com.adrdevp.ledgerflow.common.MoneyUtils;
import java.math.BigDecimal;
import java.time.Instant;

public record FxQuoteResponse(
        CurrencyCode base,
        CurrencyCode quote,
        BigDecimal rate,
        String source,
        Instant fetchedAt,
        boolean stale
) {

    public FxQuoteResponse {
        rate = rate != null ? rate.setScale(8, MoneyUtils.ROUNDING_MODE) : null;
    }
}
