package com.adrdevp.ledgerflow.admin;

import com.adrdevp.ledgerflow.account.AccountRepository;
import com.adrdevp.ledgerflow.account.AccountStatus;
import com.adrdevp.ledgerflow.account.CurrencyCode;
import com.adrdevp.ledgerflow.account.SystemTreasuryService;
import com.adrdevp.ledgerflow.admin.dto.AdminMetricsSummaryResponse;
import com.adrdevp.ledgerflow.admin.dto.AdminTransactionPageResponse;
import com.adrdevp.ledgerflow.common.MoneyUtils;
import com.adrdevp.ledgerflow.transaction.LedgerEntry;
import com.adrdevp.ledgerflow.transaction.LedgerEntryRepository;
import com.adrdevp.ledgerflow.transaction.Transaction;
import com.adrdevp.ledgerflow.transaction.TransactionRepository;
import com.adrdevp.ledgerflow.transaction.TransactionStatus;
import com.adrdevp.ledgerflow.transaction.TransactionType;
import com.adrdevp.ledgerflow.transaction.dto.TransactionResponse;
import com.adrdevp.ledgerflow.user.UserRepository;
import com.adrdevp.ledgerflow.webhook.WebhookDeliveryRepository;
import com.adrdevp.ledgerflow.webhook.WebhookDeliveryStatus;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import jakarta.persistence.criteria.Predicate;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AdminService {

    private static final int MAX_CSV_EXPORT_ROWS = 10_000;
    private static final String CSV_HEADER =
            "id,referenceCode,type,status,sourceAccountId,targetAccountId,sourceCurrency,targetCurrency,sourceAmount,targetAmount,fxRate,description,initiatedBy,createdAt\n";

    private final UserRepository userRepository;
    private final AccountRepository accountRepository;
    private final TransactionRepository transactionRepository;
    private final LedgerEntryRepository ledgerEntryRepository;
    private final WebhookDeliveryRepository webhookDeliveryRepository;
    private final CircuitBreakerRegistry circuitBreakerRegistry;

    public AdminService(
            UserRepository userRepository,
            AccountRepository accountRepository,
            TransactionRepository transactionRepository,
            LedgerEntryRepository ledgerEntryRepository,
            WebhookDeliveryRepository webhookDeliveryRepository,
            CircuitBreakerRegistry circuitBreakerRegistry
    ) {
        this.userRepository = userRepository;
        this.accountRepository = accountRepository;
        this.transactionRepository = transactionRepository;
        this.ledgerEntryRepository = ledgerEntryRepository;
        this.webhookDeliveryRepository = webhookDeliveryRepository;
        this.circuitBreakerRegistry = circuitBreakerRegistry;
    }

    @Transactional(readOnly = true)
    public AdminMetricsSummaryResponse getMetricsSummary() {
        Instant now = Instant.now();
        long totalUsers = userRepository.countByEmailNot(SystemTreasuryService.SYSTEM_USER_EMAIL);

        Map<String, Long> activeAccounts = new LinkedHashMap<>();
        for (CurrencyCode currency : CurrencyCode.values()) {
            activeAccounts.put(currency.name(), 0L);
        }
        for (Object[] row : accountRepository.countCustomerAccountsByCurrencyAndStatus(
                AccountStatus.ACTIVE, SystemTreasuryService.SYSTEM_USER_EMAIL)) {
            activeAccounts.put(String.valueOf(row[0]), ((Number) row[1]).longValue());
        }

        AdminMetricsSummaryResponse.TransactionVolumeWindow last24h = buildVolumeWindow(now.minus(Duration.ofHours(24)));
        AdminMetricsSummaryResponse.TransactionVolumeWindow last30d = buildVolumeWindow(now.minus(Duration.ofDays(30)));

        long totalDeliveries = webhookDeliveryRepository.count();
        long failedDeliveries = webhookDeliveryRepository.countByStatus(WebhookDeliveryStatus.FAILED);
        BigDecimal failureRate = totalDeliveries == 0
                ? BigDecimal.ZERO.setScale(2, RoundingMode.HALF_EVEN)
                : BigDecimal.valueOf(failedDeliveries)
                        .multiply(BigDecimal.valueOf(100))
                        .divide(BigDecimal.valueOf(totalDeliveries), 2, RoundingMode.HALF_EVEN);

        String cbState = circuitBreakerRegistry.circuitBreaker("fxProvider").getState().name();

        return new AdminMetricsSummaryResponse(
                now,
                totalUsers,
                activeAccounts,
                last24h,
                last30d,
                new AdminMetricsSummaryResponse.WebhookMetrics(totalDeliveries, failedDeliveries, failureRate),
                cbState
        );
    }

    @Transactional(readOnly = true)
    public AdminTransactionPageResponse searchTransactions(
            TransactionType type,
            TransactionStatus status,
            CurrencyCode currency,
            UUID accountId,
            Instant from,
            Instant to,
            Pageable pageable
    ) {
        Specification<Transaction> spec = buildTransactionSpec(type, status, currency, accountId, from, to);
        Page<Transaction> page = transactionRepository.findAll(spec, pageable);
        List<Transaction> transactions = page.getContent();

        Map<UUID, List<LedgerEntry>> entriesByTx = transactions.isEmpty()
                ? Collections.emptyMap()
                : ledgerEntryRepository.findAllByTransactionIdInOrderByCreatedAtAscIdAsc(
                                transactions.stream().map(Transaction::getId).toList())
                        .stream()
                        .collect(Collectors.groupingBy(entry -> entry.getTransaction().getId()));

        List<TransactionResponse> items = transactions.stream()
                .map(tx -> TransactionResponse.from(tx, entriesByTx.getOrDefault(tx.getId(), List.of())))
                .toList();

        return new AdminTransactionPageResponse(
                items,
                page.getNumber(),
                page.getSize(),
                page.getTotalElements(),
                page.getTotalPages()
        );
    }

    @Transactional(readOnly = true)
    public String exportTransactionsCsv(
            TransactionType type,
            TransactionStatus status,
            CurrencyCode currency,
            UUID accountId,
            Instant from,
            Instant to
    ) {
        Specification<Transaction> spec = buildTransactionSpec(type, status, currency, accountId, from, to);
        Page<Transaction> page = transactionRepository.findAll(
                spec,
                PageRequest.of(0, MAX_CSV_EXPORT_ROWS, Sort.by(Sort.Direction.DESC, "createdAt"))
        );

        StringBuilder csv = new StringBuilder(CSV_HEADER);
        for (Transaction tx : page.getContent()) {
            csv.append(CsvSanitizer.escape(tx.getId().toString())).append(',')
                    .append(CsvSanitizer.escape(tx.getReferenceCode())).append(',')
                    .append(CsvSanitizer.escape(tx.getType().name())).append(',')
                    .append(CsvSanitizer.escape(tx.getStatus().name())).append(',')
                    .append(CsvSanitizer.escape(tx.getSourceAccount() != null ? tx.getSourceAccount().getId().toString() : "")).append(',')
                    .append(CsvSanitizer.escape(tx.getTargetAccount() != null ? tx.getTargetAccount().getId().toString() : "")).append(',')
                    .append(CsvSanitizer.escape(tx.getSourceCurrency().name())).append(',')
                    .append(CsvSanitizer.escape(tx.getTargetCurrency().name())).append(',')
                    .append(CsvSanitizer.escape(MoneyUtils.toDisplay(tx.getSourceAmount()).toPlainString())).append(',')
                    .append(CsvSanitizer.escape(MoneyUtils.toDisplay(tx.getTargetAmount()).toPlainString())).append(',')
                    .append(CsvSanitizer.escape(tx.getFxRate().toPlainString())).append(',')
                    .append(CsvSanitizer.escape(tx.getDescription())).append(',')
                    .append(CsvSanitizer.escape(tx.getInitiatedBy().getId().toString())).append(',')
                    .append(CsvSanitizer.escape(tx.getCreatedAt().toString()))
                    .append('\n');
        }
        return csv.toString();
    }

    private AdminMetricsSummaryResponse.TransactionVolumeWindow buildVolumeWindow(Instant since) {
        long count = transactionRepository.countByCreatedAtGreaterThanEqual(since);
        Map<String, BigDecimal> volumeByCurrency = new LinkedHashMap<>();
        for (CurrencyCode currency : CurrencyCode.values()) {
            volumeByCurrency.put(currency.name(), BigDecimal.ZERO.setScale(2, RoundingMode.HALF_EVEN));
        }
        for (Object[] row : transactionRepository.sumSourceVolumeByCurrencySince(TransactionStatus.POSTED, since)) {
            BigDecimal sum = row[1] instanceof BigDecimal bd ? bd : new BigDecimal(String.valueOf(row[1]));
            volumeByCurrency.put(String.valueOf(row[0]), MoneyUtils.toDisplay(sum));
        }
        return new AdminMetricsSummaryResponse.TransactionVolumeWindow(count, volumeByCurrency);
    }

    private Specification<Transaction> buildTransactionSpec(
            TransactionType type,
            TransactionStatus status,
            CurrencyCode currency,
            UUID accountId,
            Instant from,
            Instant to
    ) {
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (type != null) {
                predicates.add(cb.equal(root.get("type"), type));
            }
            if (status != null) {
                predicates.add(cb.equal(root.get("status"), status));
            }
            if (currency != null) {
                predicates.add(cb.or(
                        cb.equal(root.get("sourceCurrency"), currency),
                        cb.equal(root.get("targetCurrency"), currency)
                ));
            }
            if (accountId != null) {
                predicates.add(cb.or(
                        cb.equal(root.get("sourceAccount").get("id"), accountId),
                        cb.equal(root.get("targetAccount").get("id"), accountId)
                ));
            }
            if (from != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("createdAt"), from));
            }
            if (to != null) {
                predicates.add(cb.lessThanOrEqualTo(root.get("createdAt"), to));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };
    }
}
