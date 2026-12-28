package com.adrdevp.ledgerflow.common.exception;

import org.springframework.http.HttpStatus;

public class DuplicateIdempotencyKeyConflictException extends DomainException {

    public DuplicateIdempotencyKeyConflictException(String message) {
        super(HttpStatus.CONFLICT, "IDEMPOTENCY_CONFLICT", "Idempotency Key Conflict", message);
    }
}
