package com.adrdevp.ledgerflow.fx.dto;

import com.adrdevp.ledgerflow.account.CurrencyCode;
import com.adrdevp.ledgerflow.common.MoneyUtils;
import java.math.BigDecimal;
import java.time.Instant;

public record FxConversionResponse(
        CurrencyCode from,
        CurrencyCode to,
        BigDecimal originalAmount,
        BigDecimal convertedAmount,
        BigDecimal rate,
        String source,
        Instant fetchedAt,
        boolean stale
) {

    public FxConversionResponse {
        originalAmount = originalAmount != null ? MoneyUtils.toDisplay(originalAmount) : null;
        convertedAmount = convertedAmount != null ? MoneyUtils.toDisplay(convertedAmount) : null;
        rate = rate != null ? rate.setScale(8, MoneyUtils.ROUNDING_MODE) : null;
    }
}
