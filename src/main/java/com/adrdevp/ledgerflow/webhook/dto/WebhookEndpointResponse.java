package com.adrdevp.ledgerflow.webhook.dto;

import com.adrdevp.ledgerflow.webhook.WebhookEndpoint;
import com.adrdevp.ledgerflow.webhook.WebhookEventType;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

public record WebhookEndpointResponse(
        UUID id,
        UUID userId,
        String targetUrl,
        List<WebhookEventType> events,
        boolean active,
        Instant createdAt
) {

    public static WebhookEndpointResponse from(WebhookEndpoint endpoint) {
        List<WebhookEventType> eventList = Arrays.stream(endpoint.getEvents().split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .map(WebhookEventType::valueOf)
                .toList();
        return new WebhookEndpointResponse(
                endpoint.getId(),
                endpoint.getUser().getId(),
                endpoint.getTargetUrl(),
                eventList,
                endpoint.isActive(),
                endpoint.getCreatedAt()
        );
    }
}
