package com.adrdevp.ledgerflow.admin;

import com.adrdevp.ledgerflow.account.CurrencyCode;
import com.adrdevp.ledgerflow.admin.dto.AdminMetricsSummaryResponse;
import com.adrdevp.ledgerflow.admin.dto.AdminTransactionPageResponse;
import com.adrdevp.ledgerflow.transaction.TransactionStatus;
import com.adrdevp.ledgerflow.transaction.TransactionType;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin")
@Tag(name = "07. Audit & Admin", description = "Immutable audit logs, operational metrics, transaction search, and CSV export (AUDITOR / ADMIN)")
public class AdminController {

    private final AdminService adminService;

    public AdminController(AdminService adminService) {
        this.adminService = adminService;
    }

    @GetMapping("/metrics/summary")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Get operational metrics summary (ADMIN only)")
    public ResponseEntity<AdminMetricsSummaryResponse> metricsSummary() {
        return ResponseEntity.ok(adminService.getMetricsSummary());
    }

    @GetMapping("/transactions")
    @PreAuthorize("hasAnyRole('AUDITOR','ADMIN')")
    @Operation(summary = "Search all transactions with pagination and filters (AUDITOR / ADMIN)")
    public ResponseEntity<AdminTransactionPageResponse> searchTransactions(
            @RequestParam(required = false) TransactionType type,
            @RequestParam(required = false) TransactionStatus status,
            @RequestParam(required = false) CurrencyCode currency,
            @RequestParam(required = false) UUID accountId,
            @RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant to,
            @PageableDefault(size = 25, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable
    ) {
        return ResponseEntity.ok(adminService.searchTransactions(type, status, currency, accountId, from, to, pageable));
    }

    @GetMapping("/transactions/export")
    @PreAuthorize("hasAnyRole('AUDITOR','ADMIN')")
    @Operation(summary = "Export filtered transactions as CSV with formula-injection protection (AUDITOR / ADMIN)")
    public ResponseEntity<byte[]> exportTransactions(
            @RequestParam(defaultValue = "csv") String format,
            @RequestParam(required = false) TransactionType type,
            @RequestParam(required = false) TransactionStatus status,
            @RequestParam(required = false) CurrencyCode currency,
            @RequestParam(required = false) UUID accountId,
            @RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant to
    ) {
        if (!"csv".equalsIgnoreCase(format)) {
            throw new IllegalArgumentException("Unsupported export format '" + format + "'. Only 'csv' is supported.");
        }
        String csv = adminService.exportTransactionsCsv(type, status, currency, accountId, from, to);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"ledgerflow-transactions.csv\"")
                .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
                .body(csv.getBytes(StandardCharsets.UTF_8));
    }
}
