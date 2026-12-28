package com.adrdevp.ledgerflow.common.exception;

import org.springframework.http.HttpStatus;

public class AccountFrozenException extends DomainException {

    public AccountFrozenException(String message) {
        super(HttpStatus.UNPROCESSABLE_ENTITY, "ACCOUNT_FROZEN", "Account Frozen", message);
    }
}
