package com.adrdevp.ledgerflow.transaction;

import com.adrdevp.ledgerflow.common.ClientIpResolver;
import com.adrdevp.ledgerflow.security.AuthenticatedUser;
import com.adrdevp.ledgerflow.transaction.dto.DepositRequest;
import com.adrdevp.ledgerflow.transaction.dto.ReverseTransactionRequest;
import com.adrdevp.ledgerflow.transaction.dto.TransactionResponse;
import com.adrdevp.ledgerflow.transaction.dto.TransferRequest;
import com.adrdevp.ledgerflow.transaction.dto.WithdrawalRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/transactions")
@Tag(name = "04. Transactions", description = "Atomic double-entry ledger operations with mandatory Idempotency-Key")
public class TransactionController {

    public static final String IDEMPOTENCY_HEADER = "Idempotency-Key";

    private final TransactionService transactionService;
    private final ClientIpResolver clientIpResolver;

    public TransactionController(TransactionService transactionService, ClientIpResolver clientIpResolver) {
        this.transactionService = transactionService;
        this.clientIpResolver = clientIpResolver;
    }

    @PostMapping("/deposits")
    @PreAuthorize("hasAnyRole('USER','ADMIN')")
    @Operation(summary = "Post a deposit (ADMIN or owner when sandbox self-deposit is enabled)")
    public ResponseEntity<TransactionResponse> deposit(
            @Parameter(description = "Unique idempotency key for this request", required = true)
            @RequestHeader(IDEMPOTENCY_HEADER) String idempotencyKey,
            @Valid @RequestBody DepositRequest request,
            @AuthenticationPrincipal AuthenticatedUser principal,
            HttpServletRequest servletRequest
    ) {
        TransactionService.ExecutionResult result = transactionService.deposit(
                request,
                idempotencyKey,
                principal,
                clientIpResolver.resolve(servletRequest)
        );
        return ResponseEntity.status(result.httpStatus()).body(result.body());
    }

    @PostMapping("/withdrawals")
    @PreAuthorize("hasAnyRole('USER','ADMIN')")
    @Operation(summary = "Post a withdrawal from an account")
    public ResponseEntity<TransactionResponse> withdraw(
            @Parameter(description = "Unique idempotency key for this request", required = true)
            @RequestHeader(IDEMPOTENCY_HEADER) String idempotencyKey,
            @Valid @RequestBody WithdrawalRequest request,
            @AuthenticationPrincipal AuthenticatedUser principal,
            HttpServletRequest servletRequest
    ) {
        TransactionService.ExecutionResult result = transactionService.withdraw(
                request,
                idempotencyKey,
                principal,
                clientIpResolver.resolve(servletRequest)
        );
        return ResponseEntity.status(result.httpStatus()).body(result.body());
    }

    @PostMapping("/transfers")
    @PreAuthorize("hasAnyRole('USER','ADMIN')")
    @Operation(summary = "Post an atomic same-currency transfer between two accounts")
    public ResponseEntity<TransactionResponse> transfer(
            @Parameter(description = "Unique idempotency key for this request", required = true)
            @RequestHeader(IDEMPOTENCY_HEADER) String idempotencyKey,
            @Valid @RequestBody TransferRequest request,
            @AuthenticationPrincipal AuthenticatedUser principal,
            HttpServletRequest servletRequest
    ) {
        TransactionService.ExecutionResult result = transactionService.transfer(
                request,
                idempotencyKey,
                principal,
                clientIpResolver.resolve(servletRequest)
        );
        return ResponseEntity.status(result.httpStatus()).body(result.body());
    }

    @PostMapping("/{id}/reverse")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Reverse a POSTED transaction with inverse append-only ledger entries (ADMIN only)")
    public ResponseEntity<TransactionResponse> reverse(
            @PathVariable UUID id,
            @Parameter(description = "Unique idempotency key for this request", required = true)
            @RequestHeader(IDEMPOTENCY_HEADER) String idempotencyKey,
            @Valid @RequestBody(required = false) ReverseTransactionRequest request,
            @AuthenticationPrincipal AuthenticatedUser principal,
            HttpServletRequest servletRequest
    ) {
        TransactionService.ExecutionResult result = transactionService.reverse(
                id,
                request,
                idempotencyKey,
                principal,
                clientIpResolver.resolve(servletRequest)
        );
        return ResponseEntity.status(result.httpStatus()).body(result.body());
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get a transaction and its double-entry ledger lines")
    public ResponseEntity<TransactionResponse> getTransaction(
            @PathVariable UUID id,
            @AuthenticationPrincipal AuthenticatedUser principal
    ) {
        return ResponseEntity.ok(transactionService.getTransaction(id, principal));
    }
}
