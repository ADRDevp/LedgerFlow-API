package com.adrdevp.ledgerflow.observability;

import com.adrdevp.ledgerflow.account.CurrencyCode;
import com.adrdevp.ledgerflow.transaction.TransactionStatus;
import com.adrdevp.ledgerflow.transaction.TransactionType;
import com.adrdevp.ledgerflow.webhook.WebhookDeliveryStatus;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

@Component
public class LedgerMetrics {

    public static final String TRANSACTIONS_TOTAL = "ledgerflow.transactions.total";
    public static final String FX_FALLBACK_TOTAL = "ledgerflow.fx.fallback.total";
    public static final String WEBHOOKS_DELIVERY_TOTAL = "ledgerflow.webhooks.delivery.total";

    private final MeterRegistry meterRegistry;

    public LedgerMetrics(MeterRegistry meterRegistry) {
        this.meterRegistry = meterRegistry;
    }

    public void recordTransaction(TransactionType type, TransactionStatus status, CurrencyCode currency) {
        meterRegistry.counter(
                TRANSACTIONS_TOTAL,
                "type", type.name(),
                "status", status.name(),
                "currency", currency.name()
        ).increment();
    }

    public void recordFxFallback(String reason) {
        meterRegistry.counter(
                FX_FALLBACK_TOTAL,
                "reason", (reason == null || reason.isBlank()) ? "unknown" : reason
        ).increment();
    }

    public void recordWebhookDelivery(WebhookDeliveryStatus status) {
        meterRegistry.counter(
                WEBHOOKS_DELIVERY_TOTAL,
                "status", status.name()
        ).increment();
    }
}
