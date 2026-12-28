package com.adrdevp.ledgerflow.account;

import com.adrdevp.ledgerflow.account.dto.AccountResponse;
import com.adrdevp.ledgerflow.account.dto.AccountStatementResponse;
import com.adrdevp.ledgerflow.account.dto.CreateAccountRequest;
import com.adrdevp.ledgerflow.account.dto.UpdateAccountStatusRequest;
import com.adrdevp.ledgerflow.common.ClientIpResolver;
import com.adrdevp.ledgerflow.security.AuthenticatedUser;
import com.adrdevp.ledgerflow.transaction.EntryType;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/accounts")
@Tag(name = "03. Accounts", description = "Multi-currency accounts and paginated statements")
public class AccountController {

    private final AccountService accountService;
    private final ClientIpResolver clientIpResolver;

    public AccountController(AccountService accountService, ClientIpResolver clientIpResolver) {
        this.accountService = accountService;
        this.clientIpResolver = clientIpResolver;
    }

    @PostMapping
    @PreAuthorize("hasAnyRole('USER','ADMIN')")
    @Operation(summary = "Create a new USD, EUR, or DOP account")
    public ResponseEntity<AccountResponse> createAccount(
            @Valid @RequestBody CreateAccountRequest request,
            @AuthenticationPrincipal AuthenticatedUser principal,
            HttpServletRequest servletRequest
    ) {
        AccountResponse response = accountService.createAccount(
                request,
                principal,
                clientIpResolver.resolve(servletRequest)
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @GetMapping
    @Operation(summary = "List authenticated user's accounts (or all customer accounts for AUDITOR/ADMIN)")
    public ResponseEntity<List<AccountResponse>> listAccounts(@AuthenticationPrincipal AuthenticatedUser principal) {
        return ResponseEntity.ok(accountService.listAccounts(principal));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get account details by ID")
    public ResponseEntity<AccountResponse> getAccount(
            @PathVariable UUID id,
            @AuthenticationPrincipal AuthenticatedUser principal
    ) {
        return ResponseEntity.ok(accountService.getAccount(id, principal));
    }

    @GetMapping("/{id}/statement")
    @Operation(summary = "Get paginated account statement with optional date and entry type filters")
    public ResponseEntity<AccountStatementResponse> getStatement(
            @PathVariable UUID id,
            @RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant to,
            @RequestParam(required = false) EntryType entryType,
            @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable,
            @AuthenticationPrincipal AuthenticatedUser principal
    ) {
        return ResponseEntity.ok(accountService.getStatement(id, from, to, entryType, pageable, principal));
    }

    @PatchMapping("/{id}/status")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Freeze, reactivate, or close an account (ADMIN only)")
    public ResponseEntity<AccountResponse> updateStatus(
            @PathVariable UUID id,
            @Valid @RequestBody UpdateAccountStatusRequest request,
            @AuthenticationPrincipal AuthenticatedUser principal,
            HttpServletRequest servletRequest
    ) {
        AccountResponse response = accountService.updateStatus(
                id,
                request,
                principal,
                clientIpResolver.resolve(servletRequest)
        );
        return ResponseEntity.ok(response);
    }
}
