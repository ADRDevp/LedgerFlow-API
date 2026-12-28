package com.adrdevp.ledgerflow.common.exception;

import org.springframework.http.HttpStatus;

public class CurrencyMismatchException extends DomainException {

    public CurrencyMismatchException(String message) {
        super(HttpStatus.UNPROCESSABLE_ENTITY, "CURRENCY_MISMATCH", "Currency Mismatch", message);
    }
}
