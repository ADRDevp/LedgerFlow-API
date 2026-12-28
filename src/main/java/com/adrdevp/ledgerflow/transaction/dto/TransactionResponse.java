package com.adrdevp.ledgerflow.transaction.dto;

import com.adrdevp.ledgerflow.account.CurrencyCode;
import com.adrdevp.ledgerflow.account.dto.LedgerEntryResponse;
import com.adrdevp.ledgerflow.common.MoneyUtils;
import com.adrdevp.ledgerflow.transaction.LedgerEntry;
import com.adrdevp.ledgerflow.transaction.Transaction;
import com.adrdevp.ledgerflow.transaction.TransactionStatus;
import com.adrdevp.ledgerflow.transaction.TransactionType;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record TransactionResponse(
        UUID id,
        String referenceCode,
        TransactionType type,
        TransactionStatus status,
        UUID sourceAccountId,
        UUID targetAccountId,
        CurrencyCode sourceCurrency,
        CurrencyCode targetCurrency,
        BigDecimal sourceAmount,
        BigDecimal targetAmount,
        BigDecimal fxRate,
        String description,
        UUID initiatedBy,
        Instant createdAt,
        List<LedgerEntryResponse> entries
) {

    public TransactionResponse {
        sourceAmount = sourceAmount != null ? MoneyUtils.toDisplay(sourceAmount) : null;
        targetAmount = targetAmount != null ? MoneyUtils.toDisplay(targetAmount) : null;
        fxRate = fxRate != null ? fxRate.setScale(8, MoneyUtils.ROUNDING_MODE) : null;
    }

    public static TransactionResponse from(Transaction tx, List<LedgerEntry> ledgerEntries) {
        return new TransactionResponse(
                tx.getId(),
                tx.getReferenceCode(),
                tx.getType(),
                tx.getStatus(),
                tx.getSourceAccount() != null ? tx.getSourceAccount().getId() : null,
                tx.getTargetAccount() != null ? tx.getTargetAccount().getId() : null,
                tx.getSourceCurrency(),
                tx.getTargetCurrency(),
                MoneyUtils.toDisplay(tx.getSourceAmount()),
                MoneyUtils.toDisplay(tx.getTargetAmount()),
                tx.getFxRate(),
                tx.getDescription(),
                tx.getInitiatedBy().getId(),
                tx.getCreatedAt(),
                ledgerEntries.stream().map(LedgerEntryResponse::from).toList()
        );
    }
}
