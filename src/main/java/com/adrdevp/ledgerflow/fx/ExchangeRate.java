package com.adrdevp.ledgerflow.fx;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * Snapshot of an exchange rate persisted in {@code exchange_rates}.
 * Currencies are stored as {@code String} so non-account seed pairs (e.g. GBP, CAD) validate cleanly.
 */
@Entity
@Table(name = "exchange_rates")
public class ExchangeRate {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "base_currency", nullable = false, length = 3, updatable = false)
    private String baseCurrency;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "quote_currency", nullable = false, length = 3, updatable = false)
    private String quoteCurrency;

    @Column(name = "rate", nullable = false, precision = 19, scale = 8, updatable = false)
    private BigDecimal rate;

    @Column(name = "source", nullable = false, length = 50, updatable = false)
    private String source;

    @Column(name = "fetched_at", nullable = false, updatable = false)
    private Instant fetchedAt;

    protected ExchangeRate() {
    }

    public ExchangeRate(
            UUID id,
            String baseCurrency,
            String quoteCurrency,
            BigDecimal rate,
            String source,
            Instant fetchedAt
    ) {
        this.id = id;
        this.baseCurrency = baseCurrency;
        this.quoteCurrency = quoteCurrency;
        this.rate = rate;
        this.source = source;
        this.fetchedAt = fetchedAt;
    }

    public UUID getId() {
        return id;
    }

    public String getBaseCurrency() {
        return baseCurrency;
    }

    public String getQuoteCurrency() {
        return quoteCurrency;
    }

    public BigDecimal getRate() {
        return rate;
    }

    public String getSource() {
        return source;
    }

    public Instant getFetchedAt() {
        return fetchedAt;
    }
}
