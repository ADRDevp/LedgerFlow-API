package com.adrdevp.ledgerflow.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class DatabaseUrlParserTest {

    @Test
    void parsesNeonPostgresqlUriWithQueryParameters() {
        String uri = "postgresql://neon_user:s3cr3tPass@ep-cool-forest-123456.us-east-2.aws.neon.tech/ledgerflow?sslmode=require&channel_binding=require";

        DatabaseUrlParser.ParsedDatabaseUrl parsed = DatabaseUrlParser.parse(uri);

        assertThat(parsed.jdbcUrl()).isEqualTo(
                "jdbc:postgresql://ep-cool-forest-123456.us-east-2.aws.neon.tech/ledgerflow?sslmode=require&channel_binding=require"
        );
        assertThat(parsed.username()).isEqualTo("neon_user");
        assertThat(parsed.password()).isEqualTo("s3cr3tPass");
    }

    @Test
    void parsesPostgresSchemeWithPortAndUrlEncodedPassword() {
        String uri = "postgres://app_user:p%40ss%3Aw%2Frd@localhost:5434/ledgerflow";

        DatabaseUrlParser.ParsedDatabaseUrl parsed = DatabaseUrlParser.parse(uri);

        assertThat(parsed.jdbcUrl()).isEqualTo("jdbc:postgresql://localhost:5434/ledgerflow");
        assertThat(parsed.username()).isEqualTo("app_user");
        assertThat(parsed.password()).isEqualTo("p@ss:w/rd");
    }

    @Test
    void passesThroughJdbcPostgresqlUrl() {
        String jdbc = "jdbc:postgresql://localhost:5434/ledgerflow";

        DatabaseUrlParser.ParsedDatabaseUrl parsed = DatabaseUrlParser.parse(jdbc);

        assertThat(parsed.jdbcUrl()).isEqualTo(jdbc);
        assertThat(parsed.username()).isNull();
        assertThat(parsed.password()).isNull();
    }

    @Test
    void rejectsUnsupportedScheme() {
        assertThatThrownBy(() -> DatabaseUrlParser.parse("mysql://user:pass@localhost:3306/db"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Unsupported database URL scheme");
    }
}
