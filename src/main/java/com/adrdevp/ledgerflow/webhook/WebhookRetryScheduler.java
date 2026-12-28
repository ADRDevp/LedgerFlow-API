package com.adrdevp.ledgerflow.webhook;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class WebhookRetryScheduler {

    private static final Logger log = LoggerFactory.getLogger(WebhookRetryScheduler.class);

    private final WebhookDeliveryService deliveryService;

    public WebhookRetryScheduler(WebhookDeliveryService deliveryService) {
        this.deliveryService = deliveryService;
    }

    @Scheduled(fixedDelayString = "${ledgerflow.webhook.retry-poll-ms:30000}")
    public void retryFailedDeliveries() {
        int processed = deliveryService.retryDueDeliveries();
        if (processed > 0) {
            log.info("Processed {} due webhook retry deliveries", processed);
        }
    }
}
