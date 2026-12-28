package com.adrdevp.ledgerflow.audit.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

@Schema(description = "Paginated audit log query result")
public record AuditLogPageResponse(
        List<AuditLogResponse> logs,
        int page,
        int size,
        long totalElements,
        int totalPages
) {
}
