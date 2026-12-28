package com.adrdevp.ledgerflow.admin.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;

@Schema(description = "Operational metrics summary for LedgerFlow administrators")
public record AdminMetricsSummaryResponse(
        Instant generatedAt,
        long totalUsers,
        Map<String, Long> activeAccountsByCurrency,
        TransactionVolumeWindow last24Hours,
        TransactionVolumeWindow last30Days,
        WebhookMetrics webhooks,
        String fxCircuitBreakerState
) {

    public record TransactionVolumeWindow(
            long transactionCount,
            Map<String, BigDecimal> postedVolumeByCurrency
    ) {
    }

    public record WebhookMetrics(
            long totalDeliveries,
            long failedDeliveries,
            BigDecimal failureRatePercent
    ) {
    }
}
