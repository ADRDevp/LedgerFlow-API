-- LedgerFlow API - Initial normalized double-entry ledger schema
-- Compatible with PostgreSQL 16 and H2 MODE=PostgreSQL (used in isolated tests)

CREATE TABLE users (
    id            UUID PRIMARY KEY,
    full_name     VARCHAR(150)             NOT NULL,
    email         VARCHAR(255)             NOT NULL UNIQUE,
    password_hash VARCHAR(255)             NOT NULL,
    role          VARCHAR(20)              NOT NULL DEFAULT 'USER'
        CHECK (role IN ('USER', 'AUDITOR', 'ADMIN')),
    enabled       BOOLEAN                  NOT NULL DEFAULT TRUE,
    created_at    TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE refresh_tokens (
    id         UUID PRIMARY KEY,
    user_id    UUID                     NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    token_hash VARCHAR(255)             NOT NULL UNIQUE,
    expires_at TIMESTAMP WITH TIME ZONE NOT NULL,
    revoked    BOOLEAN                  NOT NULL DEFAULT FALSE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE accounts (
    id             UUID PRIMARY KEY,
    user_id        UUID                     NOT NULL REFERENCES users (id),
    account_number VARCHAR(34)              NOT NULL UNIQUE,
    currency       CHAR(3)                  NOT NULL
        CHECK (currency = UPPER(currency) AND LENGTH(TRIM(currency)) = 3),
    balance        NUMERIC(19, 4)           NOT NULL DEFAULT 0
        CHECK (balance >= 0),
    status         VARCHAR(20)              NOT NULL DEFAULT 'ACTIVE'
        CHECK (status IN ('ACTIVE', 'FROZEN', 'CLOSED')),
    version        BIGINT                   NOT NULL DEFAULT 0,
    created_at     TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE transactions (
    id                UUID PRIMARY KEY,
    reference_code    VARCHAR(64)              NOT NULL UNIQUE,
    type              VARCHAR(20)              NOT NULL
        CHECK (type IN ('DEPOSIT', 'WITHDRAWAL', 'TRANSFER', 'FX_TRANSFER', 'REVERSAL')),
    status            VARCHAR(20)              NOT NULL
        CHECK (status IN ('PENDING', 'POSTED', 'FAILED', 'REVERSED')),
    source_account_id UUID                     NULL REFERENCES accounts (id),
    target_account_id UUID                     NULL REFERENCES accounts (id),
    source_currency   CHAR(3)                  NOT NULL,
    target_currency   CHAR(3)                  NOT NULL,
    source_amount     NUMERIC(19, 4)           NOT NULL
        CHECK (source_amount > 0),
    target_amount     NUMERIC(19, 4)           NOT NULL
        CHECK (target_amount > 0),
    fx_rate           NUMERIC(19, 8)           NOT NULL DEFAULT 1
        CHECK (fx_rate > 0),
    description       VARCHAR(500),
    initiated_by      UUID                     NOT NULL REFERENCES users (id),
    created_at        TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_transactions_account_present
        CHECK (source_account_id IS NOT NULL OR target_account_id IS NOT NULL),
    CONSTRAINT chk_transactions_distinct_accounts
        CHECK (source_account_id IS NULL OR target_account_id IS NULL OR source_account_id <> target_account_id)
);

-- Append-only (immutable) double-entry ledger lines
-- Engine-level mutation protection trigger is applied on PostgreSQL via db/postgresql-migration/V3__ledger_entries_immutability.sql
CREATE TABLE ledger_entries (
    id             UUID PRIMARY KEY,
    transaction_id UUID                     NOT NULL REFERENCES transactions (id),
    account_id     UUID                     NOT NULL REFERENCES accounts (id),
    entry_type     VARCHAR(10)              NOT NULL
        CHECK (entry_type IN ('DEBIT', 'CREDIT')),
    amount         NUMERIC(19, 4)           NOT NULL
        CHECK (amount > 0),
    currency       CHAR(3)                  NOT NULL,
    balance_after  NUMERIC(19, 4)           NOT NULL
        CHECK (balance_after >= 0),
    created_at     TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE idempotency_keys (
    id              UUID PRIMARY KEY,
    idempotency_key VARCHAR(128)             NOT NULL,
    user_id         UUID                     NOT NULL REFERENCES users (id),
    request_hash    VARCHAR(128)             NOT NULL,
    response_status INT                      NOT NULL,
    response_body   JSONB,
    created_at      TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    expires_at      TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_idempotency_key_user UNIQUE (idempotency_key, user_id)
);

CREATE TABLE exchange_rates (
    id             UUID PRIMARY KEY,
    base_currency  CHAR(3)                  NOT NULL,
    quote_currency CHAR(3)                  NOT NULL,
    rate           NUMERIC(19, 8)           NOT NULL
        CHECK (rate > 0),
    source         VARCHAR(50)              NOT NULL,
    fetched_at     TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_exchange_rates_distinct_currencies
        CHECK (base_currency <> quote_currency)
);

CREATE TABLE webhook_endpoints (
    id                       UUID PRIMARY KEY,
    user_id                  UUID                     NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    target_url               VARCHAR(2048)            NOT NULL,
    secret_encrypted_or_hash VARCHAR(512)             NOT NULL,
    events                   VARCHAR(500)             NOT NULL,
    active                   BOOLEAN                  NOT NULL DEFAULT TRUE,
    created_at               TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE webhook_deliveries (
    id             UUID PRIMARY KEY,
    endpoint_id    UUID                     NOT NULL REFERENCES webhook_endpoints (id) ON DELETE CASCADE,
    transaction_id UUID                     NULL REFERENCES transactions (id),
    event_type     VARCHAR(100)             NOT NULL,
    payload        JSONB                    NOT NULL,
    http_status    INT                      NULL,
    attempt_count  INT                      NOT NULL DEFAULT 0
        CHECK (attempt_count >= 0),
    status         VARCHAR(20)              NOT NULL DEFAULT 'PENDING'
        CHECK (status IN ('PENDING', 'DELIVERED', 'FAILED')),
    last_error     TEXT                     NULL,
    next_retry_at  TIMESTAMP WITH TIME ZONE NULL,
    created_at     TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE audit_logs (
    id            UUID PRIMARY KEY,
    actor_user_id UUID                     NULL REFERENCES users (id),
    action        VARCHAR(100)             NOT NULL,
    entity_type   VARCHAR(100)             NOT NULL,
    entity_id     VARCHAR(100)             NOT NULL,
    details       JSONB,
    ip_address    VARCHAR(64),
    created_at    TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- Indexes on foreign keys, query patterns, status/retry columns, and timestamps
CREATE INDEX idx_users_role ON users (role);
CREATE INDEX idx_refresh_tokens_user_id ON refresh_tokens (user_id);
CREATE INDEX idx_refresh_tokens_expires_at ON refresh_tokens (expires_at);
CREATE INDEX idx_accounts_user_id ON accounts (user_id);
CREATE INDEX idx_accounts_status ON accounts (status);
CREATE INDEX idx_transactions_source_account ON transactions (source_account_id);
CREATE INDEX idx_transactions_target_account ON transactions (target_account_id);
CREATE INDEX idx_transactions_initiated_by ON transactions (initiated_by);
CREATE INDEX idx_transactions_status_created_at ON transactions (status, created_at);
CREATE INDEX idx_ledger_entries_transaction_id ON ledger_entries (transaction_id);
CREATE INDEX idx_ledger_entries_account_created_at ON ledger_entries (account_id, created_at);
CREATE INDEX idx_idempotency_keys_expires_at ON idempotency_keys (expires_at);
CREATE INDEX idx_exchange_rates_pair_fetched_at ON exchange_rates (base_currency, quote_currency, fetched_at);
CREATE INDEX idx_webhook_endpoints_user_active ON webhook_endpoints (user_id, active);
CREATE INDEX idx_webhook_deliveries_endpoint_id ON webhook_deliveries (endpoint_id);
CREATE INDEX idx_webhook_deliveries_status_retry ON webhook_deliveries (status, next_retry_at);
CREATE INDEX idx_webhook_deliveries_transaction_id ON webhook_deliveries (transaction_id);
CREATE INDEX idx_audit_logs_actor_created_at ON audit_logs (actor_user_id, created_at);
CREATE INDEX idx_audit_logs_entity ON audit_logs (entity_type, entity_id);
CREATE INDEX idx_audit_logs_created_at ON audit_logs (created_at);
