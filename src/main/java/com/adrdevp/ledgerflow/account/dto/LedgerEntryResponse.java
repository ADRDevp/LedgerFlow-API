package com.adrdevp.ledgerflow.account.dto;

import com.adrdevp.ledgerflow.account.CurrencyCode;
import com.adrdevp.ledgerflow.common.MoneyUtils;
import com.adrdevp.ledgerflow.transaction.EntryType;
import com.adrdevp.ledgerflow.transaction.LedgerEntry;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record LedgerEntryResponse(
        UUID id,
        UUID transactionId,
        UUID accountId,
        EntryType entryType,
        BigDecimal amount,
        CurrencyCode currency,
        BigDecimal balanceAfter,
        Instant createdAt
) {

    public LedgerEntryResponse {
        amount = amount != null ? MoneyUtils.toDisplay(amount) : null;
        balanceAfter = balanceAfter != null ? MoneyUtils.toDisplay(balanceAfter) : null;
    }

    public static LedgerEntryResponse from(LedgerEntry entry) {
        return new LedgerEntryResponse(
                entry.getId(),
                entry.getTransaction().getId(),
                entry.getAccount().getId(),
                entry.getEntryType(),
                MoneyUtils.toDisplay(entry.getAmount()),
                entry.getCurrency(),
                MoneyUtils.toDisplay(entry.getBalanceAfter()),
                entry.getCreatedAt()
        );
    }
}
