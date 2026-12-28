package com.adrdevp.ledgerflow.account.dto;

import com.adrdevp.ledgerflow.account.Account;
import com.adrdevp.ledgerflow.account.AccountStatus;
import com.adrdevp.ledgerflow.account.CurrencyCode;
import com.adrdevp.ledgerflow.common.MoneyUtils;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record AccountResponse(
        UUID id,
        UUID userId,
        String accountNumber,
        CurrencyCode currency,
        BigDecimal balance,
        AccountStatus status,
        Instant createdAt
) {

    public static AccountResponse from(Account account) {
        return new AccountResponse(
                account.getId(),
                account.getUser().getId(),
                account.getAccountNumber(),
                account.getCurrency(),
                MoneyUtils.toDisplay(account.getBalance()),
                account.getStatus(),
                account.getCreatedAt()
        );
    }
}
