package com.adrdevp.ledgerflow.transaction;

import com.adrdevp.ledgerflow.account.Account;
import com.adrdevp.ledgerflow.account.AccountRepository;
import com.adrdevp.ledgerflow.account.AccountStatus;
import com.adrdevp.ledgerflow.account.SystemTreasuryService;
import com.adrdevp.ledgerflow.audit.AuditService;
import com.adrdevp.ledgerflow.common.MoneyUtils;
import com.adrdevp.ledgerflow.common.exception.AccountFrozenException;
import com.adrdevp.ledgerflow.common.exception.InsufficientFundsException;
import com.adrdevp.ledgerflow.common.exception.InvalidTransactionStateException;
import com.adrdevp.ledgerflow.common.exception.ResourceNotFoundException;
import com.adrdevp.ledgerflow.config.LedgerFlowProperties;
import com.adrdevp.ledgerflow.fx.FxService;
import com.adrdevp.ledgerflow.fx.dto.FxQuoteResponse;
import com.adrdevp.ledgerflow.observability.LedgerMetrics;
import com.adrdevp.ledgerflow.security.AuthenticatedUser;
import com.adrdevp.ledgerflow.transaction.dto.DepositRequest;
import com.adrdevp.ledgerflow.transaction.dto.ReverseTransactionRequest;
import com.adrdevp.ledgerflow.transaction.dto.TransactionResponse;
import com.adrdevp.ledgerflow.transaction.dto.TransferRequest;
import com.adrdevp.ledgerflow.transaction.dto.WithdrawalRequest;
import com.adrdevp.ledgerflow.user.User;
import com.adrdevp.ledgerflow.user.UserRepository;
import com.adrdevp.ledgerflow.webhook.LedgerDomainEvent;
import com.adrdevp.ledgerflow.webhook.WebhookEventType;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TransactionService {

    private static final BigDecimal UNIT_FX_RATE = BigDecimal.ONE.setScale(8, MoneyUtils.ROUNDING_MODE);

    private final AccountRepository accountRepository;
    private final TransactionRepository transactionRepository;
    private final LedgerEntryRepository ledgerEntryRepository;
    private final UserRepository userRepository;
    private final SystemTreasuryService systemTreasuryService;
    private final IdempotencyService idempotencyService;
    private final FxService fxService;
    private final AuditService auditService;
    private final LedgerMetrics ledgerMetrics;
    private final ApplicationEventPublisher eventPublisher;
    private final LedgerFlowProperties properties;

    public TransactionService(
            AccountRepository accountRepository,
            TransactionRepository transactionRepository,
            LedgerEntryRepository ledgerEntryRepository,
            UserRepository userRepository,
            SystemTreasuryService systemTreasuryService,
            IdempotencyService idempotencyService,
            FxService fxService,
            AuditService auditService,
            LedgerMetrics ledgerMetrics,
            ApplicationEventPublisher eventPublisher,
            LedgerFlowProperties properties
    ) {
        this.accountRepository = accountRepository;
        this.transactionRepository = transactionRepository;
        this.ledgerEntryRepository = ledgerEntryRepository;
        this.userRepository = userRepository;
        this.systemTreasuryService = systemTreasuryService;
        this.idempotencyService = idempotencyService;
        this.fxService = fxService;
        this.auditService = auditService;
        this.ledgerMetrics = ledgerMetrics;
        this.eventPublisher = eventPublisher;
        this.properties = properties;
    }

    public record ExecutionResult(int httpStatus, TransactionResponse body) {
    }

    @Transactional
    public ExecutionResult deposit(
            DepositRequest request,
            String rawIdempotencyKey,
            AuthenticatedUser principal,
            String ipAddress
    ) {
        if (!principal.isAdmin() && !isSelfDepositEnabled()) {
            throw new AccessDeniedException("Self-service deposits are disabled outside sandbox mode");
        }

        String idempotencyKey = idempotencyService.normalizeAndValidateKey(rawIdempotencyKey);
        BigDecimal amount = MoneyUtils.normalizeStorage(request.amount());
        String requestHash = idempotencyService.computeRequestHash("DEPOSIT", Map.of(
                "accountId", request.accountId().toString(),
                "amount", amount.toPlainString(),
                "description", request.description() != null ? request.description().trim() : ""
        ));

        Optional<IdempotencyService.CachedResponse> cached =
                idempotencyService.checkExisting(idempotencyKey, principal.id(), requestHash);
        if (cached.isPresent()) {
            return new ExecutionResult(
                    cached.get().status(),
                    idempotencyService.deserialize(cached.get().body(), TransactionResponse.class)
            );
        }

        Account targetLookup = accountRepository.findById(request.accountId())
                .orElseThrow(() -> new ResourceNotFoundException("Target account not found"));

        if (systemTreasuryService.isSystemAccount(targetLookup)) {
            throw new InvalidTransactionStateException("Cannot deposit directly into a system treasury account");
        }
        if (!principal.isAdmin() && !targetLookup.getUser().getId().equals(principal.id())) {
            throw new AccessDeniedException("You can only deposit into your own account");
        }

        UUID treasuryId = systemTreasuryService.getTreasuryAccountId(targetLookup.getCurrency());
        Map<UUID, Account> locked = lockAccountsInOrder(treasuryId, targetLookup.getId());
        Account treasuryAccount = locked.get(treasuryId);
        Account targetAccount = locked.get(targetLookup.getId());

        TransactionResponse response = postDoubleEntry(
                TransactionType.DEPOSIT,
                treasuryAccount,
                targetAccount,
                amount,
                amount,
                UNIT_FX_RATE,
                request.description(),
                principal.id(),
                "TRANSACTION_DEPOSIT",
                ipAddress,
                Map.of()
        );
        idempotencyService.store(idempotencyKey, principal.id(), requestHash, HttpStatus.CREATED.value(), response);
        return new ExecutionResult(HttpStatus.CREATED.value(), response);
    }

    @Transactional
    public ExecutionResult withdraw(
            WithdrawalRequest request,
            String rawIdempotencyKey,
            AuthenticatedUser principal,
            String ipAddress
    ) {
        String idempotencyKey = idempotencyService.normalizeAndValidateKey(rawIdempotencyKey);
        BigDecimal amount = MoneyUtils.normalizeStorage(request.amount());
        String requestHash = idempotencyService.computeRequestHash("WITHDRAWAL", Map.of(
                "accountId", request.accountId().toString(),
                "amount", amount.toPlainString(),
                "description", request.description() != null ? request.description().trim() : ""
        ));

        Optional<IdempotencyService.CachedResponse> cached =
                idempotencyService.checkExisting(idempotencyKey, principal.id(), requestHash);
        if (cached.isPresent()) {
            return new ExecutionResult(
                    cached.get().status(),
                    idempotencyService.deserialize(cached.get().body(), TransactionResponse.class)
            );
        }

        Account sourceLookup = accountRepository.findById(request.accountId())
                .orElseThrow(() -> new ResourceNotFoundException("Source account not found"));

        if (systemTreasuryService.isSystemAccount(sourceLookup)) {
            throw new InvalidTransactionStateException("Cannot withdraw directly from a system treasury account");
        }
        if (!principal.isAdmin() && !sourceLookup.getUser().getId().equals(principal.id())) {
            throw new AccessDeniedException("You can only withdraw from your own account");
        }

        UUID treasuryId = systemTreasuryService.getTreasuryAccountId(sourceLookup.getCurrency());
        Map<UUID, Account> locked = lockAccountsInOrder(sourceLookup.getId(), treasuryId);
        Account sourceAccount = locked.get(sourceLookup.getId());
        Account treasuryAccount = locked.get(treasuryId);

        TransactionResponse response = postDoubleEntry(
                TransactionType.WITHDRAWAL,
                sourceAccount,
                treasuryAccount,
                amount,
                amount,
                UNIT_FX_RATE,
                request.description(),
                principal.id(),
                "TRANSACTION_WITHDRAWAL",
                ipAddress,
                Map.of()
        );
        idempotencyService.store(idempotencyKey, principal.id(), requestHash, HttpStatus.CREATED.value(), response);
        return new ExecutionResult(HttpStatus.CREATED.value(), response);
    }

    @Transactional
    public ExecutionResult transfer(
            TransferRequest request,
            String rawIdempotencyKey,
            AuthenticatedUser principal,
            String ipAddress
    ) {
        String idempotencyKey = idempotencyService.normalizeAndValidateKey(rawIdempotencyKey);
        BigDecimal sourceAmount = MoneyUtils.normalizeStorage(request.amount());
        String requestHash = idempotencyService.computeRequestHash("TRANSFER", Map.of(
                "sourceAccountId", request.sourceAccountId().toString(),
                "targetAccountId", request.targetAccountId().toString(),
                "amount", sourceAmount.toPlainString(),
                "description", request.description() != null ? request.description().trim() : ""
        ));

        Optional<IdempotencyService.CachedResponse> cached =
                idempotencyService.checkExisting(idempotencyKey, principal.id(), requestHash);
        if (cached.isPresent()) {
            return new ExecutionResult(
                    cached.get().status(),
                    idempotencyService.deserialize(cached.get().body(), TransactionResponse.class)
            );
        }

        if (request.sourceAccountId().equals(request.targetAccountId())) {
            throw new InvalidTransactionStateException("Source and target accounts must be different");
        }

        Map<UUID, Account> locked = lockAccountsInOrder(request.sourceAccountId(), request.targetAccountId());
        Account sourceAccount = locked.get(request.sourceAccountId());
        Account targetAccount = locked.get(request.targetAccountId());

        if (systemTreasuryService.isSystemAccount(sourceAccount) || systemTreasuryService.isSystemAccount(targetAccount)) {
            throw new InvalidTransactionStateException("Transfers cannot directly involve system treasury accounts");
        }
        if (!principal.isAdmin() && !sourceAccount.getUser().getId().equals(principal.id())) {
            throw new AccessDeniedException("You can only transfer from your own account");
        }

        TransactionType type;
        BigDecimal targetAmount;
        BigDecimal fxRate;
        Map<String, Object> extraAuditDetails = new LinkedHashMap<>();

        if (sourceAccount.getCurrency() == targetAccount.getCurrency()) {
            type = TransactionType.TRANSFER;
            targetAmount = sourceAmount;
            fxRate = UNIT_FX_RATE;
        } else {
            FxQuoteResponse quote = fxService.resolveRate(sourceAccount.getCurrency(), targetAccount.getCurrency());
            fxRate = quote.rate().setScale(8, MoneyUtils.ROUNDING_MODE);
            targetAmount = MoneyUtils.normalizeStorage(sourceAmount.multiply(fxRate));
            if (targetAmount.compareTo(BigDecimal.ZERO) <= 0) {
                throw new InvalidTransactionStateException("Converted amount is too small to settle");
            }
            type = TransactionType.FX_TRANSFER;
            extraAuditDetails.put("fxSource", quote.source());
            extraAuditDetails.put("fxStale", quote.stale());
        }

        TransactionResponse response = postDoubleEntry(
                type,
                sourceAccount,
                targetAccount,
                sourceAmount,
                targetAmount,
                fxRate,
                request.description(),
                principal.id(),
                type == TransactionType.FX_TRANSFER ? "TRANSACTION_FX_TRANSFER" : "TRANSACTION_TRANSFER",
                ipAddress,
                extraAuditDetails
        );
        idempotencyService.store(idempotencyKey, principal.id(), requestHash, HttpStatus.CREATED.value(), response);
        return new ExecutionResult(HttpStatus.CREATED.value(), response);
    }

    @Transactional
    public ExecutionResult reverse(
            UUID originalTransactionId,
            ReverseTransactionRequest request,
            String rawIdempotencyKey,
            AuthenticatedUser principal,
            String ipAddress
    ) {
        if (!principal.isAdmin()) {
            throw new AccessDeniedException("Only ADMIN users may reverse transactions");
        }

        String idempotencyKey = idempotencyService.normalizeAndValidateKey(rawIdempotencyKey);
        String reason = (request != null && request.reason() != null) ? request.reason().trim() : "";
        String requestHash = idempotencyService.computeRequestHash("REVERSAL", Map.of(
                "transactionId", originalTransactionId.toString(),
                "reason", reason
        ));

        Optional<IdempotencyService.CachedResponse> cached =
                idempotencyService.checkExisting(idempotencyKey, principal.id(), requestHash);
        if (cached.isPresent()) {
            return new ExecutionResult(
                    cached.get().status(),
                    idempotencyService.deserialize(cached.get().body(), TransactionResponse.class)
            );
        }

        Transaction original = transactionRepository.findById(originalTransactionId)
                .orElseThrow(() -> new ResourceNotFoundException("Transaction not found"));

        if (original.getType() == TransactionType.REVERSAL) {
            throw new InvalidTransactionStateException("A reversal transaction cannot be reversed");
        }
        if (original.getStatus() != TransactionStatus.POSTED) {
            throw new InvalidTransactionStateException(
                    "Only POSTED transactions can be reversed (current status: " + original.getStatus() + ")"
            );
        }
        if (original.getSourceAccount() == null || original.getTargetAccount() == null) {
            throw new InvalidTransactionStateException("Original transaction is missing account references");
        }

        // Inverse movement: debit original target by original targetAmount, credit original source by original sourceAmount
        UUID debitAccountId = original.getTargetAccount().getId();
        UUID creditAccountId = original.getSourceAccount().getId();
        Map<UUID, Account> locked = lockAccountsInOrder(debitAccountId, creditAccountId);
        Account debitAccount = locked.get(debitAccountId);
        Account creditAccount = locked.get(creditAccountId);

        BigDecimal debitAmount = MoneyUtils.normalizeStorage(original.getTargetAmount());
        BigDecimal creditAmount = MoneyUtils.normalizeStorage(original.getSourceAmount());
        BigDecimal reversalRate = original.getSourceCurrency() == original.getTargetCurrency()
                ? UNIT_FX_RATE
                : BigDecimal.ONE.divide(original.getFxRate(), 8, MoneyUtils.ROUNDING_MODE);

        String description = reason.isEmpty()
                ? "Reversal of " + original.getReferenceCode()
                : "Reversal of " + original.getReferenceCode() + ": " + reason;

        TransactionResponse response = postDoubleEntry(
                TransactionType.REVERSAL,
                debitAccount,
                creditAccount,
                debitAmount,
                creditAmount,
                reversalRate,
                description,
                principal.id(),
                "TRANSACTION_REVERSED",
                ipAddress,
                Map.of("originalTransactionId", original.getId().toString(), "originalReference", original.getReferenceCode())
        );

        // Original ledger_entries remain completely untouched (append-only)
        original.setStatus(TransactionStatus.REVERSED);
        transactionRepository.save(original);

        idempotencyService.store(idempotencyKey, principal.id(), requestHash, HttpStatus.CREATED.value(), response);
        return new ExecutionResult(HttpStatus.CREATED.value(), response);
    }

    @Transactional(readOnly = true)
    public TransactionResponse getTransaction(UUID transactionId, AuthenticatedUser principal) {
        Transaction tx = transactionRepository.findById(transactionId)
                .orElseThrow(() -> new ResourceNotFoundException("Transaction not found"));

        if (!principal.isAuditorOrAdmin()) {
            boolean isInitiator = tx.getInitiatedBy().getId().equals(principal.id());
            boolean ownsSource = tx.getSourceAccount() != null
                    && tx.getSourceAccount().getUser().getId().equals(principal.id());
            boolean ownsTarget = tx.getTargetAccount() != null
                    && tx.getTargetAccount().getUser().getId().equals(principal.id());
            if (!isInitiator && !ownsSource && !ownsTarget) {
                throw new AccessDeniedException("You do not have access to this transaction");
            }
        }

        List<LedgerEntry> entries = ledgerEntryRepository.findAllByTransactionIdOrderByCreatedAtAscIdAsc(tx.getId());
        return TransactionResponse.from(tx, entries);
    }

    /**
     * Always acquires {@code PESSIMISTIC_WRITE} locks in ascending {@link UUID} order to eliminate deadlocks.
     */
    private Map<UUID, Account> lockAccountsInOrder(UUID firstId, UUID secondId) {
        UUID lowerId = firstId.compareTo(secondId) <= 0 ? firstId : secondId;
        UUID higherId = firstId.compareTo(secondId) <= 0 ? secondId : firstId;

        Account lower = accountRepository.findByIdForUpdate(lowerId)
                .orElseThrow(() -> new ResourceNotFoundException("Account not found: " + lowerId));
        Account higher = accountRepository.findByIdForUpdate(higherId)
                .orElseThrow(() -> new ResourceNotFoundException("Account not found: " + higherId));

        Map<UUID, Account> locked = new LinkedHashMap<>();
        locked.put(lower.getId(), lower);
        locked.put(higher.getId(), higher);
        return locked;
    }

    private TransactionResponse postDoubleEntry(
            TransactionType type,
            Account debitAccount,
            Account creditAccount,
            BigDecimal debitAmount,
            BigDecimal creditAmount,
            BigDecimal fxRate,
            String description,
            UUID actorUserId,
            String auditAction,
            String ipAddress,
            Map<String, Object> extraAuditDetails
    ) {
        assertAccountOperational(debitAccount);
        assertAccountOperational(creditAccount);

        BigDecimal normalizedDebit = MoneyUtils.normalizeStorage(debitAmount);
        BigDecimal normalizedCredit = MoneyUtils.normalizeStorage(creditAmount);
        BigDecimal normalizedRate = fxRate.setScale(8, MoneyUtils.ROUNDING_MODE);

        BigDecimal currentDebitBalance = MoneyUtils.normalizeStorage(debitAccount.getBalance());
        if (currentDebitBalance.compareTo(normalizedDebit) < 0) {
            throw new InsufficientFundsException(
                    "Insufficient funds in account " + debitAccount.getAccountNumber()
            );
        }

        BigDecimal newDebitBalance = MoneyUtils.normalizeStorage(currentDebitBalance.subtract(normalizedDebit));
        BigDecimal newCreditBalance = MoneyUtils.normalizeStorage(
                MoneyUtils.normalizeStorage(creditAccount.getBalance()).add(normalizedCredit)
        );

        debitAccount.setBalance(newDebitBalance);
        creditAccount.setBalance(newCreditBalance);
        accountRepository.save(debitAccount);
        accountRepository.save(creditAccount);

        User initiator = userRepository.getReferenceById(actorUserId);
        Instant now = Instant.now();
        UUID txId = UUID.randomUUID();
        String referenceCode = generateReferenceCode(type, txId);

        Transaction transaction = new Transaction(
                txId,
                referenceCode,
                type,
                TransactionStatus.POSTED,
                debitAccount,
                creditAccount,
                debitAccount.getCurrency(),
                creditAccount.getCurrency(),
                normalizedDebit,
                normalizedCredit,
                normalizedRate,
                description != null && !description.isBlank() ? description.trim() : null,
                initiator,
                now
        );
        transaction = transactionRepository.save(transaction);

        LedgerEntry debitEntry = new LedgerEntry(
                UUID.randomUUID(),
                transaction,
                debitAccount,
                EntryType.DEBIT,
                normalizedDebit,
                debitAccount.getCurrency(),
                newDebitBalance,
                now
        );
        LedgerEntry creditEntry = new LedgerEntry(
                UUID.randomUUID(),
                transaction,
                creditAccount,
                EntryType.CREDIT,
                normalizedCredit,
                creditAccount.getCurrency(),
                newCreditBalance,
                now
        );
        ledgerEntryRepository.save(debitEntry);
        ledgerEntryRepository.save(creditEntry);

        Map<String, Object> auditDetails = new LinkedHashMap<>();
        auditDetails.put("referenceCode", referenceCode);
        auditDetails.put("type", type.name());
        auditDetails.put("sourceAccountId", debitAccount.getId().toString());
        auditDetails.put("targetAccountId", creditAccount.getId().toString());
        auditDetails.put("sourceCurrency", debitAccount.getCurrency().name());
        auditDetails.put("targetCurrency", creditAccount.getCurrency().name());
        auditDetails.put("sourceAmount", normalizedDebit.toPlainString());
        auditDetails.put("targetAmount", normalizedCredit.toPlainString());
        auditDetails.put("fxRate", normalizedRate.toPlainString());
        auditDetails.putAll(extraAuditDetails);

        auditService.record(
                actorUserId,
                auditAction,
                "TRANSACTION",
                transaction.getId().toString(),
                auditDetails,
                ipAddress
        );
        ledgerMetrics.recordTransaction(type, TransactionStatus.POSTED, debitAccount.getCurrency());

        TransactionResponse response = TransactionResponse.from(transaction, List.of(debitEntry, creditEntry));

        Set<UUID> affectedUsers = new LinkedHashSet<>();
        affectedUsers.add(actorUserId);
        if (!systemTreasuryService.isSystemAccount(debitAccount)) {
            affectedUsers.add(debitAccount.getUser().getId());
        }
        if (!systemTreasuryService.isSystemAccount(creditAccount)) {
            affectedUsers.add(creditAccount.getUser().getId());
        }

        WebhookEventType webhookEvent = type == TransactionType.REVERSAL
                ? WebhookEventType.TRANSACTION_REVERSED
                : WebhookEventType.TRANSACTION_POSTED;
        Map<String, Object> eventData = new LinkedHashMap<>();
        eventData.put("transactionId", transaction.getId().toString());
        eventData.put("referenceCode", referenceCode);
        eventData.put("type", type.name());
        eventData.put("status", transaction.getStatus().name());
        eventData.put("sourceAccountId", debitAccount.getId().toString());
        eventData.put("targetAccountId", creditAccount.getId().toString());
        eventData.put("sourceCurrency", debitAccount.getCurrency().name());
        eventData.put("targetCurrency", creditAccount.getCurrency().name());
        eventData.put("sourceAmount", MoneyUtils.toDisplay(normalizedDebit).toPlainString());
        eventData.put("targetAmount", MoneyUtils.toDisplay(normalizedCredit).toPlainString());
        eventData.put("fxRate", normalizedRate.toPlainString());
        eventData.putAll(extraAuditDetails);

        eventPublisher.publishEvent(new LedgerDomainEvent(
                webhookEvent,
                transaction.getId(),
                affectedUsers,
                eventData,
                now
        ));

        return response;
    }

    private void assertAccountOperational(Account account) {
        if (account.getStatus() == AccountStatus.FROZEN) {
            throw new AccountFrozenException("Account " + account.getAccountNumber() + " is frozen");
        }
        if (account.getStatus() == AccountStatus.CLOSED) {
            throw new InvalidTransactionStateException("Account " + account.getAccountNumber() + " is closed");
        }
    }

    private String generateReferenceCode(TransactionType type, UUID txId) {
        String shortHex = txId.toString().replace("-", "").substring(0, 12).toUpperCase();
        return "TX-" + type.name().substring(0, 3) + "-" + shortHex;
    }

    private boolean isSelfDepositEnabled() {
        return properties.sandbox() != null && properties.sandbox().selfDepositEnabled();
    }
}
