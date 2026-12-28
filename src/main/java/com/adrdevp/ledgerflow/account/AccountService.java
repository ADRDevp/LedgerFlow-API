package com.adrdevp.ledgerflow.account;

import com.adrdevp.ledgerflow.account.dto.AccountResponse;
import com.adrdevp.ledgerflow.account.dto.AccountStatementResponse;
import com.adrdevp.ledgerflow.account.dto.CreateAccountRequest;
import com.adrdevp.ledgerflow.account.dto.LedgerEntryResponse;
import com.adrdevp.ledgerflow.account.dto.UpdateAccountStatusRequest;
import com.adrdevp.ledgerflow.audit.AuditService;
import com.adrdevp.ledgerflow.common.MoneyUtils;
import com.adrdevp.ledgerflow.common.exception.InvalidTransactionStateException;
import com.adrdevp.ledgerflow.common.exception.ResourceNotFoundException;
import com.adrdevp.ledgerflow.security.AuthenticatedUser;
import com.adrdevp.ledgerflow.transaction.EntryType;
import com.adrdevp.ledgerflow.transaction.LedgerEntry;
import com.adrdevp.ledgerflow.transaction.LedgerEntryRepository;
import com.adrdevp.ledgerflow.user.User;
import com.adrdevp.ledgerflow.user.UserRepository;
import com.adrdevp.ledgerflow.webhook.LedgerDomainEvent;
import com.adrdevp.ledgerflow.webhook.WebhookEventType;
import jakarta.persistence.criteria.Predicate;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AccountService {

    private final AccountRepository accountRepository;
    private final UserRepository userRepository;
    private final LedgerEntryRepository ledgerEntryRepository;
    private final AccountNumberGenerator accountNumberGenerator;
    private final SystemTreasuryService systemTreasuryService;
    private final AuditService auditService;
    private final ApplicationEventPublisher eventPublisher;

    public AccountService(
            AccountRepository accountRepository,
            UserRepository userRepository,
            LedgerEntryRepository ledgerEntryRepository,
            AccountNumberGenerator accountNumberGenerator,
            SystemTreasuryService systemTreasuryService,
            AuditService auditService,
            ApplicationEventPublisher eventPublisher
    ) {
        this.accountRepository = accountRepository;
        this.userRepository = userRepository;
        this.ledgerEntryRepository = ledgerEntryRepository;
        this.accountNumberGenerator = accountNumberGenerator;
        this.systemTreasuryService = systemTreasuryService;
        this.auditService = auditService;
        this.eventPublisher = eventPublisher;
    }

    @Transactional
    public AccountResponse createAccount(CreateAccountRequest request, AuthenticatedUser principal, String ipAddress) {
        User owner = userRepository.findById(principal.id())
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));

        String accountNumber = generateUniqueAccountNumber(request.currency());
        Account account = new Account(
                UUID.randomUUID(),
                owner,
                accountNumber,
                request.currency(),
                MoneyUtils.zeroStorage(),
                AccountStatus.ACTIVE,
                Instant.now()
        );
        account = accountRepository.save(account);

        auditService.record(
                principal.id(),
                "ACCOUNT_CREATED",
                "ACCOUNT",
                account.getId().toString(),
                Map.of(
                        "accountNumber", account.getAccountNumber(),
                        "currency", account.getCurrency().name()
                ),
                ipAddress
        );
        return AccountResponse.from(account);
    }

    @Transactional(readOnly = true)
    public List<AccountResponse> listAccounts(AuthenticatedUser principal) {
        List<Account> accounts = principal.isAuditorOrAdmin()
                ? accountRepository.findAllByUserEmailNotOrderByCreatedAtDesc(SystemTreasuryService.SYSTEM_USER_EMAIL)
                : accountRepository.findAllByUserIdOrderByCreatedAtDesc(principal.id());
        return accounts.stream().map(AccountResponse::from).toList();
    }

    @Transactional(readOnly = true)
    public AccountResponse getAccount(UUID accountId, AuthenticatedUser principal) {
        Account account = loadAccessibleAccount(accountId, principal);
        return AccountResponse.from(account);
    }

    @Transactional(readOnly = true)
    public AccountStatementResponse getStatement(
            UUID accountId,
            Instant from,
            Instant to,
            EntryType entryType,
            Pageable pageable,
            AuthenticatedUser principal
    ) {
        Account account = loadAccessibleAccount(accountId, principal);

        Specification<LedgerEntry> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("account").get("id"), accountId));
            if (from != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("createdAt"), from));
            }
            if (to != null) {
                predicates.add(cb.lessThanOrEqualTo(root.get("createdAt"), to));
            }
            if (entryType != null) {
                predicates.add(cb.equal(root.get("entryType"), entryType));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };

        Page<LedgerEntry> page = ledgerEntryRepository.findAll(spec, pageable);
        List<LedgerEntryResponse> entries = page.getContent().stream()
                .map(LedgerEntryResponse::from)
                .toList();

        return new AccountStatementResponse(
                AccountResponse.from(account),
                entries,
                page.getNumber(),
                page.getSize(),
                page.getTotalElements(),
                page.getTotalPages()
        );
    }

    @Transactional
    public AccountResponse updateStatus(
            UUID accountId,
            UpdateAccountStatusRequest request,
            AuthenticatedUser principal,
            String ipAddress
    ) {
        Account account = accountRepository.findByIdForUpdate(accountId)
                .orElseThrow(() -> new ResourceNotFoundException("Account not found"));

        if (systemTreasuryService.isSystemAccount(account)) {
            throw new InvalidTransactionStateException("System treasury account status cannot be modified");
        }

        if (request.status() == AccountStatus.CLOSED && account.getBalance().compareTo(BigDecimal.ZERO) > 0) {
            throw new InvalidTransactionStateException("Cannot close an account with a non-zero balance");
        }

        AccountStatus previousStatus = account.getStatus();
        account.setStatus(request.status());
        account = accountRepository.save(account);

        Map<String, Object> details = new LinkedHashMap<>();
        details.put("accountNumber", account.getAccountNumber());
        details.put("previousStatus", previousStatus.name());
        details.put("newStatus", request.status().name());
        if (request.reason() != null && !request.reason().isBlank()) {
            details.put("reason", request.reason().trim());
        }

        auditService.record(
                principal.id(),
                "ACCOUNT_STATUS_CHANGED",
                "ACCOUNT",
                account.getId().toString(),
                details,
                ipAddress
        );

        if (request.status() == AccountStatus.FROZEN) {
            eventPublisher.publishEvent(new LedgerDomainEvent(
                    WebhookEventType.ACCOUNT_FROZEN,
                    null,
                    Set.of(account.getUser().getId(), principal.id()),
                    Map.of(
                            "accountId", account.getId().toString(),
                            "accountNumber", account.getAccountNumber(),
                            "previousStatus", previousStatus.name(),
                            "newStatus", request.status().name()
                    ),
                    Instant.now()
            ));
        }

        return AccountResponse.from(account);
    }

    private Account loadAccessibleAccount(UUID accountId, AuthenticatedUser principal) {
        Account account = accountRepository.findById(accountId)
                .orElseThrow(() -> new ResourceNotFoundException("Account not found"));

        if (systemTreasuryService.isSystemAccount(account) && !principal.isAdmin()) {
            throw new AccessDeniedException("Access to system treasury account is denied");
        }

        if (!principal.isAuditorOrAdmin() && !account.getUser().getId().equals(principal.id())) {
            throw new AccessDeniedException("You do not have access to this account");
        }
        return account;
    }

    private String generateUniqueAccountNumber(CurrencyCode currency) {
        for (int attempt = 0; attempt < 10; attempt++) {
            String candidate = accountNumberGenerator.generate(currency);
            if (!accountRepository.existsByAccountNumber(candidate)) {
                return candidate;
            }
        }
        throw new IllegalStateException("Unable to generate a unique account number");
    }
}
