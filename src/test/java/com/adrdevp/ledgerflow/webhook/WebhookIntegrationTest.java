package com.adrdevp.ledgerflow.webhook;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.adrdevp.ledgerflow.security.JwtService;
import com.adrdevp.ledgerflow.user.Role;
import com.adrdevp.ledgerflow.user.User;
import com.adrdevp.ledgerflow.user.UserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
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
class WebhookIntegrationTest {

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
    private WebhookCryptoService cryptoService;

    @Autowired
    private WebhookDeliveryRepository deliveryRepository;

    @Autowired
    private WebhookDeliveryService deliveryService;

    @MockitoBean
    private LettuceConnectionFactory redisConnectionFactory;

    private HttpServer mockServer;

    @BeforeEach
    void setUp() {
        RedisConnection redisConnection = mock(RedisConnection.class);
        when(redisConnection.ping()).thenReturn("PONG");
        when(redisConnectionFactory.getConnection()).thenReturn(redisConnection);
    }

    @AfterEach
    void tearDown() {
        if (mockServer != null) {
            mockServer.stop(0);
        }
    }

    @Test
    void cryptoEncryptDecryptAndHmacSigningRoundTrip() {
        String secret = cryptoService.generateSecret();
        String encrypted = cryptoService.encryptSecret(secret);
        assertThat(encrypted).startsWith("v1:").doesNotContain(secret);
        assertThat(cryptoService.decryptSecret(encrypted)).isEqualTo(secret);

        String sig = cryptoService.signPayload(secret, "1700000000", "{\"event\":\"TRANSACTION_POSTED\"}");
        assertThat(sig).startsWith("sha256=").hasSize(7 + 64);
    }

    @Test
    void rejectsPrivateSsrfTargets() throws Exception {
        User user = createUser(Role.USER);
        String token = jwtService.generateAccessToken(user);

        mockMvc.perform(post("/api/v1/webhooks")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "targetUrl": "https://10.0.0.5/hook",
                                  "events": ["TRANSACTION_POSTED"]
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_WEBHOOK_URL"));
    }

    @Test
    void deliversSignedWebhookAfterCommitAndRetriesFailedDeliveries() throws Exception {
        AtomicInteger callCount = new AtomicInteger(0);
        AtomicReference<String> receivedBody = new AtomicReference<>();
        AtomicReference<String> receivedSignature = new AtomicReference<>();
        AtomicReference<String> receivedTimestamp = new AtomicReference<>();

        mockServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        int port = mockServer.getAddress().getPort();
        mockServer.createContext("/hook", exchange -> {
            byte[] bytes = exchange.getRequestBody().readAllBytes();
            receivedBody.set(new String(bytes, StandardCharsets.UTF_8));
            receivedSignature.set(exchange.getRequestHeaders().getFirst("X-LedgerFlow-Signature"));
            receivedTimestamp.set(exchange.getRequestHeaders().getFirst("X-LedgerFlow-Timestamp"));
            int attempt = callCount.incrementAndGet();
            int responseCode = attempt == 1 ? 500 : 200;
            exchange.sendResponseHeaders(responseCode, -1);
            exchange.close();
        });
        mockServer.start();

        User user = createUser(Role.USER);
        String token = jwtService.generateAccessToken(user);

        // Register webhook pointing to local mock server
        MvcResult createWebhookRes = mockMvc.perform(post("/api/v1/webhooks")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "targetUrl": "http://127.0.0.1:%d/hook",
                                  "events": ["TRANSACTION_POSTED"]
                                }
                                """.formatted(port)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.secret").isNotEmpty())
                .andReturn();

        JsonNode created = objectMapper.readTree(createWebhookRes.getResponse().getContentAsString());
        UUID endpointId = UUID.fromString(created.get("id").asText());
        String secret = created.get("secret").asText();

        // List endpoint must never expose secret
        mockMvc.perform(get("/api/v1/webhooks")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(endpointId.toString()))
                .andExpect(jsonPath("$[0].secret").doesNotExist());

        // Create account and deposit -> triggers AFTER_COMMIT + @Async webhook dispatch
        MvcResult acctRes = mockMvc.perform(post("/api/v1/accounts")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "currency": "USD" }
                                """))
                .andExpect(status().isCreated())
                .andReturn();
        UUID accountId = UUID.fromString(objectMapper.readTree(acctRes.getResponse().getContentAsString()).get("id").asText());

        mockMvc.perform(post("/api/v1/transactions/deposits")
                        .header("Authorization", "Bearer " + token)
                        .header("Idempotency-Key", "wh-dep-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "accountId": "%s", "amount": 75.00, "description": "Webhook trigger" }
                                """.formatted(accountId)))
                .andExpect(status().isCreated());

        // Wait up to 5s for async first delivery attempt (returns 500 -> FAILED)
        WebhookDelivery delivery = waitForFirstAttempt(endpointId);
        assertThat(delivery.getStatus()).isEqualTo(WebhookDeliveryStatus.FAILED);
        assertThat(delivery.getAttemptCount()).isEqualTo(1);
        assertThat(delivery.getHttpStatus()).isEqualTo(500);
        assertThat(delivery.getNextRetryAt()).isNotNull();

        // Verify HMAC-SHA256 signature matches exact raw JSON body
        String expectedSignature = cryptoService.signPayload(secret, receivedTimestamp.get(), receivedBody.get());
        assertThat(receivedSignature.get()).isEqualTo(expectedSignature);

        // Simulate retry timer due and invoke retry service (second attempt returns 200 -> DELIVERED)
        delivery.setNextRetryAt(Instant.now().minusSeconds(1));
        deliveryRepository.save(delivery);

        int retried = deliveryService.retryDueDeliveries();
        assertThat(retried).isEqualTo(1);

        WebhookDelivery afterRetry = deliveryRepository.findById(delivery.getId()).orElseThrow();
        assertThat(afterRetry.getStatus()).isEqualTo(WebhookDeliveryStatus.DELIVERED);
        assertThat(afterRetry.getAttemptCount()).isEqualTo(2);
        assertThat(afterRetry.getHttpStatus()).isEqualTo(200);
        assertThat(afterRetry.getNextRetryAt()).isNull();

        // Delivery history endpoint works
        mockMvc.perform(get("/api/v1/webhooks/{id}/deliveries", endpointId)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.deliveries[0].status").value("DELIVERED"));

        // Delete endpoint
        mockMvc.perform(delete("/api/v1/webhooks/{id}", endpointId)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isNoContent());
    }

    private WebhookDelivery waitForFirstAttempt(UUID endpointId) throws InterruptedException, IOException {
        long deadline = System.currentTimeMillis() + 5000L;
        while (System.currentTimeMillis() < deadline) {
            var list = deliveryRepository.findAll().stream()
                    .filter(d -> d.getEndpoint().getId().equals(endpointId) && d.getAttemptCount() >= 1)
                    .toList();
            if (!list.isEmpty()) {
                return list.getFirst();
            }
            Thread.sleep(50L);
        }
        throw new AssertionError("Timed out waiting for async webhook delivery attempt");
    }

    private User createUser(Role role) {
        return userRepository.save(new User(
                UUID.randomUUID(),
                role.name() + " WH Tester",
                role.name().toLowerCase() + "-wh-" + UUID.randomUUID() + "@ledgerflow.test",
                passwordEncoder.encode("StrongPassword1!"),
                role,
                true,
                Instant.now()
        ));
    }
}
