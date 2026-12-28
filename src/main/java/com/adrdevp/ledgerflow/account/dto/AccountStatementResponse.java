package com.adrdevp.ledgerflow.account.dto;

import java.util.List;

public record AccountStatementResponse(
        AccountResponse account,
        List<LedgerEntryResponse> entries,
        int page,
        int size,
        long totalElements,
        int totalPages
) {
}
