package com.adrdevp.ledgerflow.common.exception;

import org.springframework.http.HttpStatus;

public class InvalidWebhookUrlException extends DomainException {

    public InvalidWebhookUrlException(String message) {
        super(HttpStatus.BAD_REQUEST, "INVALID_WEBHOOK_URL", "Invalid Webhook URL", message);
    }
}
