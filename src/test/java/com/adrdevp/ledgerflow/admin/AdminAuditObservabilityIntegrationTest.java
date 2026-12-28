package com.adrdevp.ledgerflow.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.adrdevp.ledgerflow.security.JwtService;
import com.adrdevp.ledgerflow.user.Role;
import com.adrdevp.ledgerflow.user.User;
import com.adrdevp.ledgerflow.user.UserRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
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
@AutoConfigureObservability
@ActiveProfiles("test")
class AdminAuditObservabilityIntegrationTest {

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

    @MockitoBean
    private LettuceConnectionFactory redisConnectionFactory;

    @BeforeEach
    void setUpRedisMock() {
        RedisConnection redisConnection = mock(RedisConnection.class);
        when(redisConnection.ping()).thenReturn("PONG");
        when(redisConnectionFactory.getConnection()).thenReturn(redisConnection);
    }

    @Test
    void openApiAndSwaggerUiArePublicAndIncludeExpectedMetadata() throws Exception {
        mockMvc.perform(get("/"))
                .andExpect(status().is3xxRedirection())
                .andExpect(header().string("Location", "/swagger-ui.html"));

        MvcResult docsResult = mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.info.title").value("LedgerFlow API"))
                .andExpect(jsonPath("$.info.contact.name").value("Gabriel Mejía"))
                .andExpect(jsonPath("$.info.license.name").value("MIT License"))
                .andExpect(jsonPath("$.components.securitySchemes.bearerAuth.scheme").value("bearer"))
                .andExpect(jsonPath("$.components.schemas.ProblemDetail").exists())
                .andReturn();

        String docsJson = docsResult.getResponse().getContentAsString();
        assertThat(docsJson).contains(
                "Idempotency-Key",
                "01. Health",
                "02. Auth",
                "03. Accounts",
                "04. Transactions",
                "05. FX Rates",
                "06. Webhooks",
                "07. Audit & Admin"
        );

        mockMvc.perform(get("/swagger-ui.html"))
                .andExpect(status().is3xxRedirection());
    }

    @Test
    void correlationIdIsEchoedOrGenerated() throws Exception {
        mockMvc.perform(get("/api/v1/health").header("X-Correlation-Id", "req-abc-123"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Correlation-Id", "req-abc-123"));

        MvcResult generated = mockMvc.perform(get("/api/v1/health"))
                .andExpect(status().isOk())
                .andExpect(header().exists("X-Correlation-Id"))
                .andReturn();
        assertThat(generated.getResponse().getHeader("X-Correlation-Id")).isNotBlank();
    }

    @Test
    void adminAuditPrometheusRbacAndCsvFormulaInjectionProtection() throws Exception {
        User user = createUser(Role.USER);
        User auditor = createUser(Role.AUDITOR);
        User admin = createUser(Role.ADMIN);

        String userToken = jwtService.generateAccessToken(user);
        String auditorToken = jwtService.generateAccessToken(auditor);
        String adminToken = jwtService.generateAccessToken(admin);

        // Create account + deposit with CSV formula injection payload in description
        MvcResult acctRes = mockMvc.perform(post("/api/v1/accounts")
                        .header("Authorization", "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "currency": "USD" }
                                """))
                .andExpect(status().isCreated())
                .andReturn();
        UUID accountId = UUID.fromString(objectMapper.readTree(acctRes.getResponse().getContentAsString()).get("id").asText());

        mockMvc.perform(post("/api/v1/transactions/deposits")
                        .header("Authorization", "Bearer " + userToken)
                        .header("Idempotency-Key", "csv-dep-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "accountId": "%s", "amount": 42.00, "description": "=CMD|' /C calc'!A0" }
                                """.formatted(accountId)))
                .andExpect(status().isCreated());

        // USER denied on audit, admin, and prometheus
        mockMvc.perform(get("/api/v1/audit/logs").header("Authorization", "Bearer " + userToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/admin/transactions").header("Authorization", "Bearer " + userToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/admin/metrics/summary").header("Authorization", "Bearer " + userToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/actuator/prometheus").header("Authorization", "Bearer " + userToken))
                .andExpect(status().isForbidden());

        // AUDITOR allowed on audit logs, admin transactions & CSV export, denied on admin metrics summary
        mockMvc.perform(get("/api/v1/audit/logs")
                        .header("Authorization", "Bearer " + auditorToken)
                        .param("action", "TRANSACTION_DEPOSIT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").isNumber());

        mockMvc.perform(get("/api/v1/admin/transactions")
                        .header("Authorization", "Bearer " + auditorToken)
                        .param("currency", "USD"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.transactions").isArray());

        MvcResult csvRes = mockMvc.perform(get("/api/v1/admin/transactions/export")
                        .header("Authorization", "Bearer " + auditorToken)
                        .param("format", "csv"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("text/csv"))
                .andReturn();
        assertThat(csvRes.getResponse().getContentAsString()).contains("\"'=CMD|' /C calc'!A0\"");

        mockMvc.perform(get("/api/v1/admin/metrics/summary").header("Authorization", "Bearer " + auditorToken))
                .andExpect(status().isForbidden());

        // ADMIN allowed on metrics summary & Prometheus scrape containing custom metric
        mockMvc.perform(get("/api/v1/admin/metrics/summary")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalUsers").isNumber())
                .andExpect(jsonPath("$.activeAccountsByCurrency.USD").isNumber())
                .andExpect(jsonPath("$.last24Hours.transactionCount").isNumber())
                .andExpect(jsonPath("$.fxCircuitBreakerState").value("CLOSED"));

        MvcResult promRes = mockMvc.perform(get("/actuator/prometheus")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(promRes.getResponse().getContentAsString()).contains("ledgerflow_transactions_total");
    }

    private User createUser(Role role) {
        return userRepository.save(new User(
                UUID.randomUUID(),
                role.name() + " Obs Tester",
                role.name().toLowerCase() + "-obs-" + UUID.randomUUID() + "@ledgerflow.test",
                passwordEncoder.encode("StrongPassword1!"),
                role,
                true,
                Instant.now()
        ));
    }
}
