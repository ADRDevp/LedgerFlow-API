package com.adrdevp.ledgerflow.transaction;

import com.adrdevp.ledgerflow.account.Account;
import com.adrdevp.ledgerflow.account.CurrencyCode;
import com.adrdevp.ledgerflow.user.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "transactions")
public class Transaction {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "reference_code", nullable = false, unique = true, length = 64, updatable = false)
    private String referenceCode;

    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false, length = 20, updatable = false)
    private TransactionType type;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private TransactionStatus status;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "source_account_id")
    private Account sourceAccount;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "target_account_id")
    private Account targetAccount;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "source_currency", nullable = false, length = 3, updatable = false)
    private CurrencyCode sourceCurrency;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "target_currency", nullable = false, length = 3, updatable = false)
    private CurrencyCode targetCurrency;

    @Column(name = "source_amount", nullable = false, precision = 19, scale = 4, updatable = false)
    private BigDecimal sourceAmount;

    @Column(name = "target_amount", nullable = false, precision = 19, scale = 4, updatable = false)
    private BigDecimal targetAmount;

    @Column(name = "fx_rate", nullable = false, precision = 19, scale = 8, updatable = false)
    private BigDecimal fxRate;

    @Column(name = "description", length = 500, updatable = false)
    private String description;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "initiated_by", nullable = false, updatable = false)
    private User initiatedBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected Transaction() {
    }

    public Transaction(
            UUID id,
            String referenceCode,
            TransactionType type,
            TransactionStatus status,
            Account sourceAccount,
            Account targetAccount,
            CurrencyCode sourceCurrency,
            CurrencyCode targetCurrency,
            BigDecimal sourceAmount,
            BigDecimal targetAmount,
            BigDecimal fxRate,
            String description,
            User initiatedBy,
            Instant createdAt
    ) {
        this.id = id;
        this.referenceCode = referenceCode;
        this.type = type;
        this.status = status;
        this.sourceAccount = sourceAccount;
        this.targetAccount = targetAccount;
        this.sourceCurrency = sourceCurrency;
        this.targetCurrency = targetCurrency;
        this.sourceAmount = sourceAmount;
        this.targetAmount = targetAmount;
        this.fxRate = fxRate;
        this.description = description;
        this.initiatedBy = initiatedBy;
        this.createdAt = createdAt;
    }

    public UUID getId() {
        return id;
    }

    public String getReferenceCode() {
        return referenceCode;
    }

    public TransactionType getType() {
        return type;
    }

    public TransactionStatus getStatus() {
        return status;
    }

    public void setStatus(TransactionStatus status) {
        this.status = status;
    }

    public Account getSourceAccount() {
        return sourceAccount;
    }

    public Account getTargetAccount() {
        return targetAccount;
    }

    public CurrencyCode getSourceCurrency() {
        return sourceCurrency;
    }

    public CurrencyCode getTargetCurrency() {
        return targetCurrency;
    }

    public BigDecimal getSourceAmount() {
        return sourceAmount;
    }

    public BigDecimal getTargetAmount() {
        return targetAmount;
    }

    public BigDecimal getFxRate() {
        return fxRate;
    }

    public String getDescription() {
        return description;
    }

    public User getInitiatedBy() {
        return initiatedBy;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
