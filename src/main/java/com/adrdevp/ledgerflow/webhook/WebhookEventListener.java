package com.adrdevp.ledgerflow.webhook;

import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
public class WebhookEventListener {

    private final WebhookDeliveryService deliveryService;

    public WebhookEventListener(WebhookDeliveryService deliveryService) {
        this.deliveryService = deliveryService;
    }

    @Async("webhookTaskExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onDomainEvent(LedgerDomainEvent event) {
        deliveryService.dispatchEvent(event);
    }
}
