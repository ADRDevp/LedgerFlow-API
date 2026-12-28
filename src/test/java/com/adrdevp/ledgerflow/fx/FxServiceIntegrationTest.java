package com.adrdevp.ledgerflow.fx;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.adrdevp.ledgerflow.account.CurrencyCode;
import com.adrdevp.ledgerflow.security.JwtService;
import com.adrdevp.ledgerflow.user.Role;
import com.adrdevp.ledgerflow.user.User;
import com.adrdevp.ledgerflow.user.UserRepository;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class FxServiceIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JwtService jwtService;

    @MockitoBean
    private LettuceConnectionFactory redisConnectionFactory;

    @MockitoBean
    private FxRateClient fxRateClient;

    @BeforeEach
    void setUpRedisDownSimulation() {
        RedisConnection redisConnection = mock(RedisConnection.class);
        when(redisConnection.ping()).thenReturn("PONG");
        when(redisConnectionFactory.getConnection()).thenThrow(new RuntimeException("Redis down"));
        when(fxRateClient.fetchLatestRatesAsync(any(CurrencyCode.class)))
                .thenReturn(CompletableFuture.failedFuture(new RuntimeException("External FX API unreachable")));
    }

    @Test
    void ratesConvertAndSyncDegradeGracefullyWithoutRedisOrExternalApi() throws Exception {
        User user = createUser(Role.USER);
        User admin = createUser(Role.ADMIN);
        String userToken = jwtService.generateAccessToken(user);
        String adminToken = jwtService.generateAccessToken(admin);

        // Fallback DB rates marked stale: true even when Redis throws
        mockMvc.perform(get("/api/v1/fx/rates")
                        .header("Authorization", "Bearer " + userToken)
                        .param("base", "USD")
                        .param("quotes", "EUR,DOP"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.base").value("USD"))
                .andExpect(jsonPath("$.rates.length()").value(2))
                .andExpect(jsonPath("$.rates[0].stale").value(true))
                .andExpect(jsonPath("$.rates[1].stale").value(true))
                .andExpect(jsonPath("$.rates[1].source").value("SEED_FALLBACK"));

        // Convert 100 USD -> DOP using seeded rate (60.50)
        mockMvc.perform(get("/api/v1/fx/convert")
                        .header("Authorization", "Bearer " + userToken)
                        .param("from", "USD")
                        .param("to", "DOP")
                        .param("amount", "100"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.originalAmount").value(100.00))
                .andExpect(jsonPath("$.convertedAmount").value(6050.00))
                .andExpect(jsonPath("$.stale").value(true));

        // USER cannot trigger /fx/sync
        mockMvc.perform(post("/api/v1/fx/sync")
                        .header("Authorization", "Bearer " + userToken))
                .andExpect(status().isForbidden());

        // ADMIN /fx/sync degrades cleanly to fallback rates when external provider is unreachable
        mockMvc.perform(post("/api/v1/fx/sync")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.degraded").value(true))
                .andExpect(jsonPath("$.rates.length()").value(6));
    }

    private User createUser(Role role) {
        return userRepository.save(new User(
                UUID.randomUUID(),
                role.name() + " FX Tester",
                role.name().toLowerCase() + "-fx-" + UUID.randomUUID() + "@ledgerflow.test",
                passwordEncoder.encode("StrongPassword1!"),
                role,
                true,
                Instant.now()
        ));
    }
}
