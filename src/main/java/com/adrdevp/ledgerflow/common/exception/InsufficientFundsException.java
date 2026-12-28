package com.adrdevp.ledgerflow.common.exception;

import org.springframework.http.HttpStatus;

public class InsufficientFundsException extends DomainException {

    public InsufficientFundsException(String message) {
        super(HttpStatus.UNPROCESSABLE_ENTITY, "INSUFFICIENT_FUNDS", "Insufficient Funds", message);
    }
}
