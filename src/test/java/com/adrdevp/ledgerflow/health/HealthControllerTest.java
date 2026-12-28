package com.adrdevp.ledgerflow.health;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class HealthControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockitoBean
    private LettuceConnectionFactory redisConnectionFactory;

    @BeforeEach
    void setUpRedisMock() {
        RedisConnection redisConnection = mock(RedisConnection.class);
        when(redisConnection.ping()).thenReturn("PONG");
        when(redisConnectionFactory.getConnection()).thenReturn(redisConnection);
    }

    @Test
    void flywayAppliesAllTablesAndSeedsFallbackFxRates() {
        List<String> expectedTables = List.of(
                "users",
                "refresh_tokens",
                "accounts",
                "transactions",
                "ledger_entries",
                "idempotency_keys",
                "exchange_rates",
                "webhook_endpoints",
                "webhook_deliveries",
                "audit_logs"
        );

        List<String> existingTables = jdbcTemplate.queryForList(
                "SELECT LOWER(TABLE_NAME) FROM INFORMATION_SCHEMA.TABLES WHERE TABLE_SCHEMA = 'public'",
                String.class
        );
        assertThat(existingTables).containsAll(expectedTables);

        Integer fallbackCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM exchange_rates WHERE source = 'SEED_FALLBACK'",
                Integer.class
        );
        assertThat(fallbackCount).isNotNull().isGreaterThanOrEqualTo(10);

        Integer usdDop = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM exchange_rates WHERE base_currency = 'USD' AND quote_currency = 'DOP' AND source = 'SEED_FALLBACK'",
                Integer.class
        );
        Integer eurUsd = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM exchange_rates WHERE base_currency = 'EUR' AND quote_currency = 'USD' AND source = 'SEED_FALLBACK'",
                Integer.class
        );
        assertThat(usdDop).isEqualTo(1);
        assertThat(eurUsd).isEqualTo(1);
    }

    @Test
    void healthEndpointReturnsComponentStatusesWithoutAuthentication() throws Exception {
        mockMvc.perform(get("/api/v1/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.components.postgresql.status").value("UP"))
                .andExpect(jsonPath("$.components.redis.status").value("UP"))
                .andExpect(jsonPath("$.components.fx.status").value("FALLBACK_ONLY"))
                .andExpect(jsonPath("$.components.fx.details.fallbackRatesAvailable").value(14));
    }

    @Test
    void actuatorHealthEndpointIsPubliclyAccessible() throws Exception {
        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
    }
}
