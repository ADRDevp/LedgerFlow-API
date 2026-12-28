package com.adrdevp.ledgerflow.webhook.dto;

import java.util.List;

public record WebhookDeliveryPageResponse(
        List<WebhookDeliveryResponse> deliveries,
        int page,
        int size,
        long totalElements,
        int totalPages
) {
}
