package com.adrdevp.ledgerflow.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class RedisUrlNormalizerTest {

    @Test
    void upgradesUpstashRedisSchemeToRedissTlsAndTrimsWhitespace() {
        String raw = "  redis://default:my%40secret@flying-cobra-12345.upstash.io:6379  ";

        RedisUrlNormalizer.ParsedRedisUrl parsed = RedisUrlNormalizer.parse(raw);

        assertThat(parsed.ssl()).isTrue();
        assertThat(parsed.normalizedUrl()).startsWith("rediss://");
        assertThat(parsed.host()).isEqualTo("flying-cobra-12345.upstash.io");
        assertThat(parsed.port()).isEqualTo(6379);
        assertThat(parsed.username()).isEqualTo("default");
        assertThat(parsed.password()).isEqualTo("my@secret");
    }

    @Test
    void preservesLocalNonTlsRedisUrl() {
        RedisUrlNormalizer.ParsedRedisUrl parsed = RedisUrlNormalizer.parse("redis://localhost:6381");

        assertThat(parsed.ssl()).isFalse();
        assertThat(parsed.host()).isEqualTo("localhost");
        assertThat(parsed.port()).isEqualTo(6381);
        assertThat(parsed.database()).isZero();
    }

    @Test
    void rejectsUnsupportedScheme() {
        assertThatThrownBy(() -> RedisUrlNormalizer.parse("http://localhost:6379"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Unsupported Redis URL scheme");
    }
}
