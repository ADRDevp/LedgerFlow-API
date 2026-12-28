package com.adrdevp.ledgerflow.transaction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.adrdevp.ledgerflow.audit.AuditLogRepository;
import com.adrdevp.ledgerflow.security.JwtService;
import com.adrdevp.ledgerflow.user.Role;
import com.adrdevp.ledgerflow.user.User;
import com.adrdevp.ledgerflow.user.UserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class TransactionIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private LedgerEntryRepository ledgerEntryRepository;

    @Autowired
    private TransactionRepository transactionRepository;

    @Autowired
    private AuditLogRepository auditLogRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JwtService jwtService;

    @MockitoBean
    private LettuceConnectionFactory redisConnectionFactory;

    @BeforeEach
    void setUpRedisMock() {
        RedisConnection redisConnection = mock(RedisConnection.class);
        when(redisConnection.ping()).thenReturn("PONG");
        when(redisConnectionFactory.getConnection()).thenReturn(redisConnection);
    }

    @Test
    void depositTransferWithdrawalIdempotencyAndAdminReversalWorkAtomically() throws Exception {
        User alice = createUser(Role.USER);
        User bob = createUser(Role.USER);
        User admin = createUser(Role.ADMIN);

        String tokenAlice = jwtService.generateAccessToken(alice);
        String tokenBob = jwtService.generateAccessToken(bob);
        String tokenAdmin = jwtService.generateAccessToken(admin);

        UUID aliceUsd = createAccount(tokenAlice, "USD");
        UUID bobUsd = createAccount(tokenBob, "USD");
        UUID bobEur = createAccount(tokenBob, "EUR");

        // Missing Idempotency-Key returns 400 ProblemDetail
        mockMvc.perform(post("/api/v1/transactions/deposits")
                        .header("Authorization", "Bearer " + tokenAlice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "accountId": "%s", "amount": 500.00 }
                                """.formatted(aliceUsd)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MISSING_REQUIRED_HEADER"));

        // Deposit 500.00 into Alice's USD account
        String depKey = "dep-" + UUID.randomUUID();
        String depBody = """
                { "accountId": "%s", "amount": 500.00, "description": "Initial deposit" }
                """.formatted(aliceUsd);

        MvcResult depResult1 = mockMvc.perform(post("/api/v1/transactions/deposits")
                        .header("Authorization", "Bearer " + tokenAlice)
                        .header("Idempotency-Key", depKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(depBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.type").value("DEPOSIT"))
                .andExpect(jsonPath("$.status").value("POSTED"))
                .andExpect(jsonPath("$.entries.length()").value(2))
                .andReturn();

        UUID depositTxId = UUID.fromString(
                objectMapper.readTree(depResult1.getResponse().getContentAsString()).get("id").asText()
        );

        // Idempotent replay returns exact same transaction without moving money again
        MvcResult depResult2 = mockMvc.perform(post("/api/v1/transactions/deposits")
                        .header("Authorization", "Bearer " + tokenAlice)
                        .header("Idempotency-Key", depKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(depBody))
                .andExpect(status().isCreated())
                .andReturn();

        assertThat(depResult2.getResponse().getContentAsString())
                .isEqualTo(depResult1.getResponse().getContentAsString());

        // Same key with different payload returns 409 Conflict
        mockMvc.perform(post("/api/v1/transactions/deposits")
                        .header("Authorization", "Bearer " + tokenAlice)
                        .header("Idempotency-Key", depKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "accountId": "%s", "amount": 999.00, "description": "Tampered" }
                                """.formatted(aliceUsd)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_CONFLICT"));

        // Alice balance is still exactly 500.00
        assertBalance(tokenAlice, aliceUsd, "500.00");

        // Cross-currency FX_TRANSFER from Alice USD (100.00) -> Bob EUR using fallback FX rate
        MvcResult fxTransferResult = mockMvc.perform(post("/api/v1/transactions/transfers")
                        .header("Authorization", "Bearer " + tokenAlice)
                        .header("Idempotency-Key", "fx-tr-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "sourceAccountId": "%s", "targetAccountId": "%s", "amount": 100.00, "description": "Cross-currency payout" }
                                """.formatted(aliceUsd, bobEur)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.type").value("FX_TRANSFER"))
                .andExpect(jsonPath("$.status").value("POSTED"))
                .andExpect(jsonPath("$.sourceCurrency").value("USD"))
                .andExpect(jsonPath("$.targetCurrency").value("EUR"))
                .andExpect(jsonPath("$.entries.length()").value(2))
                .andReturn();

        JsonNode fxJson = objectMapper.readTree(fxTransferResult.getResponse().getContentAsString());
        UUID fxTransferTxId = UUID.fromString(fxJson.get("id").asText());
        String expectedEur = fxJson.get("targetAmount").asText();
        assertThat(new BigDecimal(fxJson.get("fxRate").asText())).isGreaterThan(BigDecimal.ZERO);
        assertBalance(tokenAlice, aliceUsd, "400.00");
        assertBalance(tokenBob, bobEur, expectedEur);

        // Admin reverses FX_TRANSFER cleanly restoring both balances
        mockMvc.perform(post("/api/v1/transactions/{id}/reverse", fxTransferTxId)
                        .header("Authorization", "Bearer " + tokenAdmin)
                        .header("Idempotency-Key", "fx-rev-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "reason": "FX reversal test" }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.type").value("REVERSAL"))
                .andExpect(jsonPath("$.status").value("POSTED"));

        assertBalance(tokenAlice, aliceUsd, "500.00");
        assertBalance(tokenBob, bobEur, "0.00");

        // Transfer 150.25 from Alice USD -> Bob USD
        MvcResult transferResult = mockMvc.perform(post("/api/v1/transactions/transfers")
                        .header("Authorization", "Bearer " + tokenAlice)
                        .header("Idempotency-Key", "tr-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "sourceAccountId": "%s", "targetAccountId": "%s", "amount": 150.25, "description": "Invoice #1" }
                                """.formatted(aliceUsd, bobUsd)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.type").value("TRANSFER"))
                .andExpect(jsonPath("$.entries.length()").value(2))
                .andReturn();

        UUID transferTxId = UUID.fromString(
                objectMapper.readTree(transferResult.getResponse().getContentAsString()).get("id").asText()
        );
        assertBalancedDoubleEntry(transferTxId);
        assertBalance(tokenAlice, aliceUsd, "349.75");
        assertBalance(tokenBob, bobUsd, "150.25");

        // Insufficient funds withdrawal returns 422
        mockMvc.perform(post("/api/v1/transactions/withdrawals")
                        .header("Authorization", "Bearer " + tokenBob)
                        .header("Idempotency-Key", "wd-fail-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "accountId": "%s", "amount": 200.00 }
                                """.formatted(bobUsd)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("INSUFFICIENT_FUNDS"));

        // Valid withdrawal 50.00 from Bob USD
        mockMvc.perform(post("/api/v1/transactions/withdrawals")
                        .header("Authorization", "Bearer " + tokenBob)
                        .header("Idempotency-Key", "wd-ok-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "accountId": "%s", "amount": 50.00, "description": "ATM" }
                                """.formatted(bobUsd)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.type").value("WITHDRAWAL"))
                .andExpect(jsonPath("$.entries.length()").value(2));

        assertBalance(tokenBob, bobUsd, "100.25");

        // Non-admin cannot reverse transaction
        mockMvc.perform(post("/api/v1/transactions/{id}/reverse", transferTxId)
                        .header("Authorization", "Bearer " + tokenAlice)
                        .header("Idempotency-Key", "rev-deny-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "reason": "Unauthorized" }
                                """))
                .andExpect(status().isForbidden());

        // Deposit 50.00 to Bob USD so he has enough to reverse the 150.25 transfer
        mockMvc.perform(post("/api/v1/transactions/deposits")
                        .header("Authorization", "Bearer " + tokenAdmin)
                        .header("Idempotency-Key", "dep-bob-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "accountId": "%s", "amount": 50.00, "description": "Cover reversal" }
                                """.formatted(bobUsd)))
                .andExpect(status().isCreated());

        List<LedgerEntry> originalEntriesBefore = ledgerEntryRepository
                .findAllByTransactionIdOrderByCreatedAtAscIdAsc(transferTxId);

        // Admin reverses the transfer
        MvcResult reversalResult = mockMvc.perform(post("/api/v1/transactions/{id}/reverse", transferTxId)
                        .header("Authorization", "Bearer " + tokenAdmin)
                        .header("Idempotency-Key", "rev-ok-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "reason": "Chargeback" }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.type").value("REVERSAL"))
                .andExpect(jsonPath("$.status").value("POSTED"))
                .andExpect(jsonPath("$.entries.length()").value(2))
                .andReturn();

        UUID reversalTxId = UUID.fromString(
                objectMapper.readTree(reversalResult.getResponse().getContentAsString()).get("id").asText()
        );
        assertBalancedDoubleEntry(reversalTxId);

        // Original transaction is marked REVERSED, and its original ledger_entries remain untouched
        Transaction originalTx = transactionRepository.findById(transferTxId).orElseThrow();
        assertThat(originalTx.getStatus()).isEqualTo(TransactionStatus.REVERSED);
        List<LedgerEntry> originalEntriesAfter = ledgerEntryRepository
                .findAllByTransactionIdOrderByCreatedAtAscIdAsc(transferTxId);
        assertThat(originalEntriesAfter).hasSameSizeAs(originalEntriesBefore);
        assertThat(originalEntriesAfter).extracting(LedgerEntry::getId)
                .containsExactlyElementsOf(originalEntriesBefore.stream().map(LedgerEntry::getId).toList());

        assertBalance(tokenAlice, aliceUsd, "500.00");
        assertBalance(tokenBob, bobUsd, "0.00");

        // Audit logs recorded for deposit and reversal
        assertThat(auditLogRepository.findAllByEntityTypeAndEntityIdOrderByCreatedAtDesc("TRANSACTION", depositTxId.toString()))
                .anyMatch(log -> "TRANSACTION_DEPOSIT".equals(log.getAction()));
        assertThat(auditLogRepository.findAllByEntityTypeAndEntityIdOrderByCreatedAtDesc("TRANSACTION", reversalTxId.toString()))
                .anyMatch(log -> "TRANSACTION_REVERSED".equals(log.getAction()));

        // Frozen account rejects transfer with 422
        mockMvc.perform(patch("/api/v1/accounts/{id}/status", aliceUsd)
                        .header("Authorization", "Bearer " + tokenAdmin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "status": "FROZEN", "reason": "Test freeze" }
                                """))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/transactions/transfers")
                        .header("Authorization", "Bearer " + tokenAlice)
                        .header("Idempotency-Key", "tr-frozen-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "sourceAccountId": "%s", "targetAccountId": "%s", "amount": 10.00 }
                                """.formatted(aliceUsd, bobUsd)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("ACCOUNT_FROZEN"));
    }

    private void assertBalancedDoubleEntry(UUID transactionId) {
        List<LedgerEntry> entries = ledgerEntryRepository.findAllByTransactionIdOrderByCreatedAtAscIdAsc(transactionId);
        assertThat(entries).hasSize(2);
        BigDecimal debits = entries.stream()
                .filter(e -> e.getEntryType() == EntryType.DEBIT)
                .map(LedgerEntry::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal credits = entries.stream()
                .filter(e -> e.getEntryType() == EntryType.CREDIT)
                .map(LedgerEntry::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        assertThat(debits).isEqualByComparingTo(credits);
    }

    private void assertBalance(String token, UUID accountId, String expected) throws Exception {
        MvcResult res = mockMvc.perform(get("/api/v1/accounts/{id}", accountId)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode json = objectMapper.readTree(res.getResponse().getContentAsString());
        assertThat(new BigDecimal(json.get("balance").asText()))
                .isEqualByComparingTo(new BigDecimal(expected));
    }

    private UUID createAccount(String token, String currency) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/accounts")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "currency": "%s" }
                                """.formatted(currency)))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).get("id").asText());
    }

    private User createUser(Role role) {
        return userRepository.save(new User(
                UUID.randomUUID(),
                role.name() + " Tester",
                role.name().toLowerCase() + "-" + UUID.randomUUID() + "@ledgerflow.test",
                passwordEncoder.encode("StrongPassword1!"),
                role,
                true,
                Instant.now()
        ));
    }
}
