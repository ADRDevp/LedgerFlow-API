package com.adrdevp.ledgerflow.webhook;

import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public record LedgerDomainEvent(
        WebhookEventType eventType,
        UUID transactionId,
        Set<UUID> affectedUserIds,
        Map<String, Object> data,
        Instant occurredAt
) {
}
