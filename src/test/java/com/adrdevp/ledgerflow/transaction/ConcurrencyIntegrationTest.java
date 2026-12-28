package com.adrdevp.ledgerflow.transaction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.adrdevp.ledgerflow.account.Account;
import com.adrdevp.ledgerflow.account.AccountRepository;
import com.adrdevp.ledgerflow.account.AccountService;
import com.adrdevp.ledgerflow.account.CurrencyCode;
import com.adrdevp.ledgerflow.account.dto.CreateAccountRequest;
import com.adrdevp.ledgerflow.common.exception.InsufficientFundsException;
import com.adrdevp.ledgerflow.security.AuthenticatedUser;
import com.adrdevp.ledgerflow.transaction.dto.DepositRequest;
import com.adrdevp.ledgerflow.transaction.dto.TransferRequest;
import com.adrdevp.ledgerflow.user.Role;
import com.adrdevp.ledgerflow.user.User;
import com.adrdevp.ledgerflow.user.UserRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@SpringBootTest
@ActiveProfiles("test")
class ConcurrencyIntegrationTest {

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private AccountService accountService;

    @Autowired
    private AccountRepository accountRepository;

    @Autowired
    private TransactionService transactionService;

    @Autowired
    private LedgerEntryRepository ledgerEntryRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @MockitoBean
    private LettuceConnectionFactory redisConnectionFactory;

    @BeforeEach
    void setUpRedisMock() {
        RedisConnection redisConnection = mock(RedisConnection.class);
        when(redisConnection.ping()).thenReturn("PONG");
        when(redisConnectionFactory.getConnection()).thenReturn(redisConnection);
    }

    @Test
    void concurrentTransfersNeverOverdraftAndKeepLedgerBalanced() throws Exception {
        User alice = createUser();
        User bob = createUser();
        AuthenticatedUser alicePrincipal = new AuthenticatedUser(alice.getId(), alice.getEmail(), alice.getFullName(), Role.USER, true);
        AuthenticatedUser bobPrincipal = new AuthenticatedUser(bob.getId(), bob.getEmail(), bob.getFullName(), Role.USER, true);

        UUID aliceUsd = accountService.createAccount(new CreateAccountRequest(CurrencyCode.USD), alicePrincipal, "127.0.0.1").id();
        UUID bobUsd = accountService.createAccount(new CreateAccountRequest(CurrencyCode.USD), bobPrincipal, "127.0.0.1").id();

        transactionService.deposit(
                new DepositRequest(aliceUsd, new BigDecimal("100.00"), "Concurrency seed"),
                "conc-seed-" + UUID.randomUUID(),
                alicePrincipal,
                "127.0.0.1"
        );

        int threads = 8;
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger succeeded = new AtomicInteger(0);
        AtomicInteger insufficientFunds = new AtomicInteger(0);
        List<UUID> postedTxIds = java.util.Collections.synchronizedList(new ArrayList<>());

        try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
            List<Future<Void>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                final String key = "conc-tr-" + i + "-" + UUID.randomUUID();
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    start.await();
                    try {
                        var result = transactionService.transfer(
                                new TransferRequest(aliceUsd, bobUsd, new BigDecimal("30.00"), "Concurrent transfer"),
                                key,
                                alicePrincipal,
                                "127.0.0.1"
                        );
                        succeeded.incrementAndGet();
                        postedTxIds.add(result.body().id());
                    } catch (InsufficientFundsException ex) {
                        insufficientFunds.incrementAndGet();
                    }
                    return null;
                }));
            }
            ready.await();
            start.countDown();
            for (Future<Void> future : futures) {
                future.get();
            }
        }

        assertThat(succeeded.get()).isEqualTo(3);
        assertThat(insufficientFunds.get()).isEqualTo(5);

        Account aliceFinal = accountRepository.findById(aliceUsd).orElseThrow();
        Account bobFinal = accountRepository.findById(bobUsd).orElseThrow();

        assertThat(aliceFinal.getBalance()).isEqualByComparingTo("10.0000");
        assertThat(aliceFinal.getBalance()).isGreaterThanOrEqualTo(BigDecimal.ZERO);
        assertThat(bobFinal.getBalance()).isEqualByComparingTo("90.0000");
        assertThat(aliceFinal.getBalance().add(bobFinal.getBalance())).isEqualByComparingTo("100.0000");

        List<LedgerEntry> entries = ledgerEntryRepository.findAllByTransactionIdInOrderByCreatedAtAscIdAsc(postedTxIds);
        assertThat(entries).hasSize(6);
        BigDecimal totalDebit = entries.stream()
                .filter(e -> e.getEntryType() == EntryType.DEBIT)
                .map(LedgerEntry::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal totalCredit = entries.stream()
                .filter(e -> e.getEntryType() == EntryType.CREDIT)
                .map(LedgerEntry::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        assertThat(totalDebit).isEqualByComparingTo("90.0000");
        assertThat(totalCredit).isEqualByComparingTo("90.0000");
    }

    private User createUser() {
        return userRepository.save(new User(
                UUID.randomUUID(),
                "Conc User",
                "conc-" + UUID.randomUUID() + "@ledgerflow.test",
                passwordEncoder.encode("StrongPassword1!"),
                Role.USER,
                true,
                Instant.now()
        ));
    }
}
