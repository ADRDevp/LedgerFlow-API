package com.adrdevp.ledgerflow.fx.dto;

import java.time.Instant;
import java.util.List;

public record FxSyncResponse(
        int syncedPairs,
        Instant syncedAt,
        boolean degraded,
        String message,
        List<FxQuoteResponse> rates
) {
}
