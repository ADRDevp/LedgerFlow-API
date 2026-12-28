package com.adrdevp.ledgerflow.webhook;

import com.adrdevp.ledgerflow.config.LedgerFlowProperties;
import com.adrdevp.ledgerflow.observability.LedgerMetrics;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

@Service
public class WebhookDeliveryService {

    private static final Logger log = LoggerFactory.getLogger(WebhookDeliveryService.class);
    public static final String HEADER_SIGNATURE = "X-LedgerFlow-Signature";
    public static final String HEADER_TIMESTAMP = "X-LedgerFlow-Timestamp";
    public static final String HEADER_EVENT = "X-LedgerFlow-Event";
    public static final String HEADER_DELIVERY_ID = "X-LedgerFlow-Delivery";

    private final WebhookEndpointRepository endpointRepository;
    private final WebhookDeliveryRepository deliveryRepository;
    private final WebhookCryptoService cryptoService;
    private final RestClient webhookRestClient;
    private final ObjectMapper objectMapper;
    private final LedgerMetrics ledgerMetrics;
    private final int maxAttempts;
    private final long retryBaseDelaySeconds;

    public WebhookDeliveryService(
            WebhookEndpointRepository endpointRepository,
            WebhookDeliveryRepository deliveryRepository,
            WebhookCryptoService cryptoService,
            @Qualifier("webhookRestClient") RestClient webhookRestClient,
            ObjectMapper objectMapper,
            LedgerMetrics ledgerMetrics,
            LedgerFlowProperties properties
    ) {
        this.endpointRepository = endpointRepository;
        this.deliveryRepository = deliveryRepository;
        this.cryptoService = cryptoService;
        this.webhookRestClient = webhookRestClient;
        this.objectMapper = objectMapper;
        this.ledgerMetrics = ledgerMetrics;
        this.maxAttempts = (properties.webhook() != null && properties.webhook().maxAttempts() > 0)
                ? properties.webhook().maxAttempts()
                : 5;
        this.retryBaseDelaySeconds = (properties.webhook() != null && properties.webhook().retryBaseDelaySeconds() > 0)
                ? properties.webhook().retryBaseDelaySeconds()
                : 30L;
    }

    public void dispatchEvent(LedgerDomainEvent event) {
        if (event.affectedUserIds() == null || event.affectedUserIds().isEmpty()) {
            return;
        }
        List<WebhookEndpoint> candidates = endpointRepository.findAllByActiveTrueAndUserIdIn(event.affectedUserIds());
        for (WebhookEndpoint endpoint : candidates) {
            if (!isSubscribed(endpoint, event.eventType())) {
                continue;
            }
            Map<String, Object> envelope = new LinkedHashMap<>();
            envelope.put("event", event.eventType().name());
            envelope.put("occurredAt", event.occurredAt().toString());
            envelope.put("data", event.data());
            JsonNode payloadNode = objectMapper.valueToTree(envelope);

            WebhookDelivery delivery = new WebhookDelivery(
                    UUID.randomUUID(),
                    endpoint,
                    event.transactionId(),
                    event.eventType().name(),
                    payloadNode,
                    WebhookDeliveryStatus.PENDING,
                    Instant.now()
            );
            delivery = deliveryRepository.save(delivery);
            attemptDelivery(delivery.getId());
        }
    }

    public void attemptDelivery(UUID deliveryId) {
        Optional<WebhookDelivery> deliveryOpt = deliveryRepository.findByIdWithEndpoint(deliveryId);
        if (deliveryOpt.isEmpty()) {
            return;
        }
        WebhookDelivery delivery = deliveryOpt.get();
        if (delivery.getStatus() == WebhookDeliveryStatus.DELIVERED || delivery.getAttemptCount() >= maxAttempts) {
            return;
        }

        int attempt = delivery.getAttemptCount() + 1;
        delivery.setAttemptCount(attempt);

        try {
            String rawBody = objectMapper.writeValueAsString(delivery.getPayload());
            String timestamp = String.valueOf(Instant.now().getEpochSecond());
            String plaintextSecret = cryptoService.decryptSecret(delivery.getEndpoint().getSecretEncrypted());
            String signature = cryptoService.signPayload(plaintextSecret, timestamp, rawBody);

            ResponseEntity<Void> response = webhookRestClient.post()
                    .uri(delivery.getEndpoint().getTargetUrl())
                    .contentType(MediaType.APPLICATION_JSON)
                    .header(HEADER_EVENT, delivery.getEventType())
                    .header(HEADER_DELIVERY_ID, delivery.getId().toString())
                    .header(HEADER_TIMESTAMP, timestamp)
                    .header(HEADER_SIGNATURE, signature)
                    .body(rawBody)
                    .retrieve()
                    .toBodilessEntity();

            int statusCode = response.getStatusCode().value();
            delivery.setHttpStatus(statusCode);
            if (response.getStatusCode().is2xxSuccessful()) {
                delivery.setStatus(WebhookDeliveryStatus.DELIVERED);
                delivery.setLastError(null);
                delivery.setNextRetryAt(null);
            } else {
                markFailed(delivery, attempt, "Unexpected HTTP status: " + statusCode);
            }
        } catch (RestClientResponseException ex) {
            delivery.setHttpStatus(ex.getStatusCode().value());
            markFailed(delivery, attempt, "HTTP " + ex.getStatusCode().value() + ": " + truncate(ex.getMessage()));
        } catch (JsonProcessingException ex) {
            markFailed(delivery, attempt, "Payload serialization error: " + truncate(ex.getMessage()));
        } catch (Exception ex) {
            markFailed(delivery, attempt, truncate(ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName()));
        }

        deliveryRepository.save(delivery);
        ledgerMetrics.recordWebhookDelivery(delivery.getStatus());
    }

    public int retryDueDeliveries() {
        List<WebhookDelivery> due = deliveryRepository
                .findAllByStatusAndAttemptCountLessThanAndNextRetryAtLessThanEqual(
                        WebhookDeliveryStatus.FAILED,
                        maxAttempts,
                        Instant.now()
                );
        for (WebhookDelivery delivery : due) {
            attemptDelivery(delivery.getId());
        }
        return due.size();
    }

    private void markFailed(WebhookDelivery delivery, int attempt, String error) {
        delivery.setStatus(WebhookDeliveryStatus.FAILED);
        delivery.setLastError(error);
        if (attempt < maxAttempts) {
            long delaySeconds = retryBaseDelaySeconds * (1L << Math.min(attempt - 1, 10));
            delivery.setNextRetryAt(Instant.now().plusSeconds(delaySeconds));
        } else {
            delivery.setNextRetryAt(null);
        }
        log.warn("Webhook delivery {} failed (attempt {}/{}): {}", delivery.getId(), attempt, maxAttempts, error);
    }

    private boolean isSubscribed(WebhookEndpoint endpoint, WebhookEventType eventType) {
        return Arrays.stream(endpoint.getEvents().split(","))
                .map(String::trim)
                .anyMatch(e -> e.equals(eventType.name()));
    }

    private String truncate(String text) {
        if (text == null) {
            return null;
        }
        return text.length() > 1000 ? text.substring(0, 1000) : text;
    }
}
