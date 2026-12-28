package com.adrdevp.ledgerflow.webhook.dto;

import com.adrdevp.ledgerflow.webhook.WebhookDelivery;
import com.adrdevp.ledgerflow.webhook.WebhookDeliveryStatus;
import java.time.Instant;
import java.util.UUID;

public record WebhookDeliveryResponse(
        UUID id,
        UUID endpointId,
        UUID transactionId,
        String eventType,
        Integer httpStatus,
        int attemptCount,
        WebhookDeliveryStatus status,
        String lastError,
        Instant nextRetryAt,
        Instant createdAt
) {

    public static WebhookDeliveryResponse from(WebhookDelivery delivery) {
        return new WebhookDeliveryResponse(
                delivery.getId(),
                delivery.getEndpoint().getId(),
                delivery.getTransactionId(),
                delivery.getEventType(),
                delivery.getHttpStatus(),
                delivery.getAttemptCount(),
                delivery.getStatus(),
                delivery.getLastError(),
                delivery.getNextRetryAt(),
                delivery.getCreatedAt()
        );
    }
}
