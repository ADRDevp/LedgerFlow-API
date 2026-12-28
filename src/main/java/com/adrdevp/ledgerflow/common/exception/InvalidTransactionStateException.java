package com.adrdevp.ledgerflow.common.exception;

import org.springframework.http.HttpStatus;

public class InvalidTransactionStateException extends DomainException {

    public InvalidTransactionStateException(String message) {
        super(HttpStatus.UNPROCESSABLE_ENTITY, "INVALID_TRANSACTION_STATE", "Invalid Transaction State", message);
    }
}
