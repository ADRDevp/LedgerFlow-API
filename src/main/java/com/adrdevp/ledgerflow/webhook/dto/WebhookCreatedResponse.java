package com.adrdevp.ledgerflow.webhook.dto;

import com.adrdevp.ledgerflow.webhook.WebhookEventType;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record WebhookCreatedResponse(
        UUID id,
        UUID userId,
        String targetUrl,
        List<WebhookEventType> events,
        boolean active,
        Instant createdAt,
        String secret
) {
}
