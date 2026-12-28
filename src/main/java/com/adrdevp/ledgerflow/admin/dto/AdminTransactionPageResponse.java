package com.adrdevp.ledgerflow.admin.dto;

import com.adrdevp.ledgerflow.transaction.dto.TransactionResponse;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

@Schema(description = "Paginated administrative transaction view")
public record AdminTransactionPageResponse(
        List<TransactionResponse> transactions,
        int page,
        int size,
        long totalElements,
        int totalPages
) {
}
