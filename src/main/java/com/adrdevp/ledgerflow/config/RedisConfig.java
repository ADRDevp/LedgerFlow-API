package com.adrdevp.ledgerflow.config;

import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisPassword;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceClientConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;

@Configuration
public class RedisConfig {

    private static final Logger log = LoggerFactory.getLogger(RedisConfig.class);

    @Bean
    public LettuceConnectionFactory redisConnectionFactory(LedgerFlowProperties properties) {
        String rawUrl = (properties.redis() != null && properties.redis().url() != null)
                ? properties.redis().url()
                : "redis://localhost:6381";
        long timeoutMs = (properties.redis() != null && properties.redis().timeoutMs() > 0)
                ? properties.redis().timeoutMs()
                : 2000L;

        RedisUrlNormalizer.ParsedRedisUrl parsed = RedisUrlNormalizer.parse(rawUrl);

        RedisStandaloneConfiguration standaloneConfig = new RedisStandaloneConfiguration(parsed.host(), parsed.port());
        standaloneConfig.setDatabase(parsed.database());
        if (parsed.username() != null) {
            standaloneConfig.setUsername(parsed.username());
        }
        if (parsed.password() != null) {
            standaloneConfig.setPassword(RedisPassword.of(parsed.password()));
        }

        LettuceClientConfiguration.LettuceClientConfigurationBuilder clientBuilder =
                LettuceClientConfiguration.builder().commandTimeout(Duration.ofMillis(timeoutMs));
        if (parsed.ssl()) {
            clientBuilder.useSsl();
            log.info("Configured Redis Lettuce connection with TLS enabled for host={}:{}", parsed.host(), parsed.port());
        } else {
            log.info("Configured Redis Lettuce connection without TLS for host={}:{}", parsed.host(), parsed.port());
        }

        return new LettuceConnectionFactory(standaloneConfig, clientBuilder.build());
    }
}
