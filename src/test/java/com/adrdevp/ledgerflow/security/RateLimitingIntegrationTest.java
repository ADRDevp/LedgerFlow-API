package com.adrdevp.ledgerflow.security;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class RateLimitingIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private LettuceConnectionFactory redisConnectionFactory;

    @BeforeEach
    void simulateRedisOffline() {
        when(redisConnectionFactory.getConnection()).thenThrow(new RuntimeException("Redis unreachable"));
    }

    @Test
    void authEndpointEnforces15RequestsPerMinuteWithInMemoryFallback() throws Exception {
        String dedicatedTestIp = "203.0.113.42";
        String loginBody = """
                { "email": "nobody@ledgerflow.test", "password": "WrongPassword1!" }
                """;

        for (int i = 1; i <= 15; i++) {
            mockMvc.perform(post("/api/v1/auth/login")
                            .header("X-Forwarded-For", dedicatedTestIp)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(loginBody))
                    .andExpect(status().isUnauthorized())
                    .andExpect(header().string("X-RateLimit-Limit", "15"))
                    .andExpect(header().string("X-RateLimit-Remaining", String.valueOf(15 - i)));
        }

        // 16th request within the same minute must return 429 ProblemDetail with Retry-After
        mockMvc.perform(post("/api/v1/auth/login")
                        .header("X-Forwarded-For", dedicatedTestIp)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"))
                .andExpect(header().string("X-RateLimit-Limit", "15"))
                .andExpect(header().string("X-RateLimit-Remaining", "0"))
                .andExpect(jsonPath("$.code").value("RATE_LIMIT_EXCEEDED"))
                .andExpect(jsonPath("$.status").value(429));
    }
}
