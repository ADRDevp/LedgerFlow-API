package com.adrdevp.ledgerflow.webhook.dto;

import com.adrdevp.ledgerflow.webhook.WebhookEventType;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import java.util.Set;

@Schema(description = "Register a new outgoing HMAC-SHA256 webhook endpoint")
public record CreateWebhookRequest(
        @Schema(description = "Public HTTPS destination URL (HTTP localhost allowed only in dev/test)", example = "https://hooks.example.com/ledgerflow")
        @NotBlank(message = "targetUrl is required")
        @Size(max = 2048, message = "targetUrl must not exceed 2048 characters")
        String targetUrl,

        @Schema(description = "Subscribed event types", example = "[\"TRANSACTION_POSTED\",\"ACCOUNT_FROZEN\"]")
        @NotEmpty(message = "At least one event type must be subscribed")
        Set<WebhookEventType> events
) {
}
