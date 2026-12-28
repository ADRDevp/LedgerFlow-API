package com.adrdevp.ledgerflow.common.exception;

import org.springframework.http.HttpStatus;

public class InvalidTokenException extends DomainException {

    public InvalidTokenException(String message) {
        super(HttpStatus.UNAUTHORIZED, "INVALID_TOKEN", "Invalid Token", message);
    }
}
