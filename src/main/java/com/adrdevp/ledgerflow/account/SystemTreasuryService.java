package com.adrdevp.ledgerflow.account;

import com.adrdevp.ledgerflow.common.MoneyUtils;
import com.adrdevp.ledgerflow.common.exception.ResourceNotFoundException;
import com.adrdevp.ledgerflow.user.Role;
import com.adrdevp.ledgerflow.user.User;
import com.adrdevp.ledgerflow.user.UserRepository;
import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Maintains internal system treasury accounts (one per supported currency) so deposits and
 * withdrawals always generate two balanced {@code ledger_entries} (DEBIT + CREDIT) while
 * respecting non-negative balance CHECK constraints across all accounts.
 */
@Component
@Order(1)
public class SystemTreasuryService implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(SystemTreasuryService.class);
    public static final String SYSTEM_USER_EMAIL = "system@ledgerflow.internal";
    public static final String TREASURY_PREFIX = "LF-SYS-";
    private static final BigDecimal INITIAL_RESERVE = MoneyUtils.normalizeStorage(new BigDecimal("1000000000.0000"));
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final UserRepository userRepository;
    private final AccountRepository accountRepository;
    private final PasswordEncoder passwordEncoder;

    public SystemTreasuryService(
            UserRepository userRepository,
            AccountRepository accountRepository,
            PasswordEncoder passwordEncoder
    ) {
        this.userRepository = userRepository;
        this.accountRepository = accountRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        User systemUser = userRepository.findByEmailIgnoreCase(SYSTEM_USER_EMAIL)
                .orElseGet(this::createSystemUser);

        for (CurrencyCode currency : CurrencyCode.values()) {
            String accountNumber = TREASURY_PREFIX + currency.name();
            if (!accountRepository.existsByAccountNumber(accountNumber)) {
                Account treasury = new Account(
                        UUID.randomUUID(),
                        systemUser,
                        accountNumber,
                        currency,
                        INITIAL_RESERVE,
                        AccountStatus.ACTIVE,
                        Instant.now()
                );
                accountRepository.save(treasury);
                log.info("Initialized internal treasury account {}", accountNumber);
            }
        }
    }

    @Transactional(readOnly = true)
    public UUID getTreasuryAccountId(CurrencyCode currency) {
        String accountNumber = TREASURY_PREFIX + currency.name();
        return accountRepository.findByAccountNumber(accountNumber)
                .map(Account::getId)
                .orElseThrow(() -> new ResourceNotFoundException("System treasury account not found for " + currency));
    }

    public boolean isSystemAccount(Account account) {
        return account != null && account.getAccountNumber() != null
                && account.getAccountNumber().startsWith(TREASURY_PREFIX);
    }

    private User createSystemUser() {
        byte[] randomBytes = new byte[32];
        SECURE_RANDOM.nextBytes(randomBytes);
        String unusablePassword = Base64.getUrlEncoder().withoutPadding().encodeToString(randomBytes);
        User systemUser = new User(
                UUID.randomUUID(),
                "LedgerFlow System Treasury",
                SYSTEM_USER_EMAIL,
                passwordEncoder.encode(unusablePassword),
                Role.ADMIN,
                false,
                Instant.now()
        );
        return userRepository.save(systemUser);
    }
}
