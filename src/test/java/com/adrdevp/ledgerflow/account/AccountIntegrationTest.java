package com.adrdevp.ledgerflow.account;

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
import java.time.Instant;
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
class AccountIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private AuditLogRepository auditLogRepository;

    @MockitoBean
    private LettuceConnectionFactory redisConnectionFactory;

    @BeforeEach
    void setUpRedisMock() {
        RedisConnection redisConnection = mock(RedisConnection.class);
        when(redisConnection.ping()).thenReturn("PONG");
        when(redisConnectionFactory.getConnection()).thenReturn(redisConnection);
    }

    @Test
    void multiCurrencyCreationRbacIsolationFreezeAuditAndStatementFiltering() throws Exception {
        User userA = createUser(Role.USER);
        User userB = createUser(Role.USER);
        User auditor = createUser(Role.AUDITOR);
        User admin = createUser(Role.ADMIN);

        String tokenA = jwtService.generateAccessToken(userA);
        String tokenB = jwtService.generateAccessToken(userB);
        String tokenAuditor = jwtService.generateAccessToken(auditor);
        String tokenAdmin = jwtService.generateAccessToken(admin);

        // User A creates a USD account
        MvcResult createResult = mockMvc.perform(post("/api/v1/accounts")
                        .header("Authorization", "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "currency": "USD" }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.currency").value("USD"))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.accountNumber").value(org.hamcrest.Matchers.startsWith("LF-USD-")))
                .andReturn();

        UUID accountAId = UUID.fromString(
                objectMapper.readTree(createResult.getResponse().getContentAsString()).get("id").asText()
        );

        // Deposit so statement has a CREDIT entry
        mockMvc.perform(post("/api/v1/transactions/deposits")
                        .header("Authorization", "Bearer " + tokenA)
                        .header("Idempotency-Key", "acct-dep-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "accountId": "%s", "amount": 250.00, "description": "Initial funding" }
                                """.formatted(accountAId)))
                .andExpect(status().isCreated());

        // User B cannot view User A's account
        mockMvc.perform(get("/api/v1/accounts/{id}", accountAId)
                        .header("Authorization", "Bearer " + tokenB))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));

        // User B listing returns empty
        mockMvc.perform(get("/api/v1/accounts")
                        .header("Authorization", "Bearer " + tokenB))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));

        // Auditor can view User A's account and filtered statement, cannot create or freeze
        mockMvc.perform(get("/api/v1/accounts/{id}", accountAId)
                        .header("Authorization", "Bearer " + tokenAuditor))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balance").value(250.00));

        MvcResult statementResult = mockMvc.perform(get("/api/v1/accounts/{id}/statement", accountAId)
                        .header("Authorization", "Bearer " + tokenAuditor)
                        .param("entryType", "CREDIT")
                        .param("page", "0")
                        .param("size", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.entries[0].entryType").value("CREDIT"))
                .andExpect(jsonPath("$.entries[0].amount").value(250.00))
                .andReturn();

        JsonNode statementJson = objectMapper.readTree(statementResult.getResponse().getContentAsString());
        assertThat(statementJson.get("account").get("id").asText()).isEqualTo(accountAId.toString());

        // Non-admin cannot freeze account
        mockMvc.perform(patch("/api/v1/accounts/{id}/status", accountAId)
                        .header("Authorization", "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "status": "FROZEN", "reason": "Unauthorized attempt" }
                                """))
                .andExpect(status().isForbidden());

        // Admin freezes account and writes audit_logs
        mockMvc.perform(patch("/api/v1/accounts/{id}/status", accountAId)
                        .header("Authorization", "Bearer " + tokenAdmin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "status": "FROZEN", "reason": "Fraud review" }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("FROZEN"));

        assertThat(auditLogRepository.findAllByEntityTypeAndEntityIdOrderByCreatedAtDesc("ACCOUNT", accountAId.toString()))
                .anyMatch(log -> "ACCOUNT_STATUS_CHANGED".equals(log.getAction()));

        // Statement with future `from` returns empty page
        mockMvc.perform(get("/api/v1/accounts/{id}/statement", accountAId)
                        .header("Authorization", "Bearer " + tokenAuditor)
                        .param("from", Instant.now().plusSeconds(3600).toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0));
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
