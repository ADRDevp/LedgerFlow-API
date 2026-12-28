# Arquitectura — LedgerFlow API

**LedgerFlow API** es un backend financiero 100 % en **Java 21 + Spring Boot 3.5** con **Swagger UI** como punto de entrada interactivo. Este documento resume sus componentes, modelo de datos y flujos críticos mediante diagramas Mermaid.

---

## 1. Diagrama de Componentes

```mermaid
flowchart LR
    Client["Cliente REST / Swagger UI / Postman"] -->|"HTTPS + JWT + Idempotency-Key"| Filters["Filtros: CorrelationId -> JWT -> RateLimit"]
    Filters --> API["LedgerFlow API (Spring Boot 3.5)"]
    API -->|"JPA + Flyway + PESSIMISTIC_WRITE"| PG["Neon PostgreSQL 16 (Ledger Inmutable)"]
    API -->|"Lettuce TLS rediss://"| Redis["Upstash Redis (Caché FX + Rate Limit)"]
    API -->|"Resilience4j (CB + Retry + TimeLimiter)"| FX["REST API Externa FX (open.er-api.com)"]
    API -.->|"AFTER_COMMIT + @Async + HMAC-SHA256"| WH["Receptores de Webhooks Externos"]
    Admin["ADMIN / Scraper"] -->|"Bearer ADMIN JWT"| Prom["Actuator /prometheus + Micrometer"]
    Prom --- API
```

---

## 2. Diagrama Entidad-Relación (ER)

La tabla `ledger_entries` es estrictamente **append-only (inmutable)**; en PostgreSQL, los triggers PL/pgSQL definidos en `db/postgresql-migration/V3__ledger_entries_immutability.sql` impiden operaciones `UPDATE` y `DELETE`.

```mermaid
erDiagram
    users ||--o{ refresh_tokens : "has"
    users ||--o{ accounts : "owns"
    users ||--o{ transactions : "initiates"
    users ||--o{ idempotency_keys : "scopes"
    users ||--o{ webhook_endpoints : "registers"
    users ||--o{ audit_logs : "acts"

    accounts ||--o{ transactions : "source_or_target"
    accounts ||--o{ ledger_entries : "records"
    transactions ||--|{ ledger_entries : "balanced_pair"
    transactions ||--o{ webhook_deliveries : "triggers"
    webhook_endpoints ||--o{ webhook_deliveries : "receives"

    users {
        uuid id PK
        varchar full_name
        varchar email UK
        varchar password_hash
        varchar role "USER | AUDITOR | ADMIN"
        boolean enabled
        timestamptz created_at
    }

    refresh_tokens {
        uuid id PK
        uuid user_id FK
        varchar token_hash UK "SHA-256"
        timestamptz expires_at
        boolean revoked
        timestamptz created_at
    }

    accounts {
        uuid id PK
        uuid user_id FK
        varchar account_number UK
        char3 currency "USD | EUR | DOP"
        numeric balance "CHECK >= 0"
        varchar status "ACTIVE | FROZEN | CLOSED"
        bigint version "Optimistic lock"
        timestamptz created_at
    }

    transactions {
        uuid id PK
        varchar reference_code UK
        varchar type "DEPOSIT | WITHDRAWAL | TRANSFER | FX_TRANSFER | REVERSAL"
        varchar status "PENDING | POSTED | FAILED | REVERSED"
        uuid source_account_id FK
        uuid target_account_id FK
        char3 source_currency
        char3 target_currency
        numeric source_amount "CHECK > 0"
        numeric target_amount "CHECK > 0"
        numeric fx_rate "CHECK > 0"
        varchar description
        uuid initiated_by FK
        timestamptz created_at
    }

    ledger_entries {
        uuid id PK "APPEND-ONLY IMMUTABLE"
        uuid transaction_id FK
        uuid account_id FK
        varchar entry_type "DEBIT | CREDIT"
        numeric amount "CHECK > 0"
        char3 currency
        numeric balance_after "CHECK >= 0"
        timestamptz created_at
    }

    idempotency_keys {
        uuid id PK
        varchar idempotency_key "UK with user_id"
        uuid user_id FK
        varchar request_hash "SHA-256"
        int response_status
        jsonb response_body
        timestamptz created_at
        timestamptz expires_at
    }

    exchange_rates {
        uuid id PK
        char3 base_currency
        char3 quote_currency
        numeric rate "NUMERIC(19,8)"
        varchar source
        timestamptz fetched_at
    }

    webhook_endpoints {
        uuid id PK
        uuid user_id FK
        varchar target_url
        varchar secret_encrypted_or_hash "AES-256-GCM"
        varchar events
        boolean active
        timestamptz created_at
    }

    webhook_deliveries {
        uuid id PK
        uuid endpoint_id FK
        uuid transaction_id FK
        varchar event_type
        jsonb payload
        int http_status
        int attempt_count
        varchar status "PENDING | DELIVERED | FAILED"
        text last_error
        timestamptz next_retry_at
        timestamptz created_at
    }

    audit_logs {
        uuid id PK
        uuid actor_user_id FK
        varchar action
        varchar entity_type
        varchar entity_id
        jsonb details
        varchar ip_address
        timestamptz created_at
    }
```

---

## 3. Diagramas de Secuencia

### 3.1 Transferencia `FX_TRANSFER` Idempotente y Libre de Deadlocks

```mermaid
sequenceDiagram
    actor C as Cliente / Swagger UI
    participant T as TransactionController
    participant S as TransactionService
    participant I as IdempotencyService
    participant FX as FxService
    participant DB as PostgreSQL
    participant E as ApplicationEventPublisher

    C->>T: POST /api/v1/transactions/transfers (JWT + Idempotency-Key)
    T->>S: transfer(request, idempotencyKey, principal)
    S->>I: checkExisting(key, userId, sha256(canonicalPayload))
    alt Clave existente con hash distinto
        I-->>C: 409 Conflict (IDEMPOTENCY_CONFLICT)
    else Clave existente con mismo hash
        I-->>C: Replay exacto (201 + response_body cacheado)
    else Clave nueva
        S->>DB: SELECT ... FOR UPDATE (account.id menor)
        S->>DB: SELECT ... FOR UPDATE (account.id mayor)
        Note over S,DB: Orden determinístico por UUID evita deadlocks
        S->>FX: resolveRate(sourceCurrency, targetCurrency)
        FX-->>S: FxQuoteResponse(rate, source, stale)
        S->>S: BigDecimal multiply con RoundingMode.HALF_EVEN
        S->>DB: UPDATE accounts (debit & credit balances)
        S->>DB: INSERT transactions (FX_TRANSFER, POSTED)
        S->>DB: INSERT 2 ledger_entries (DEBIT + CREDIT)
        S->>DB: INSERT audit_logs
        S->>DB: INSERT idempotency_keys (response_body JSONB)
        S->>E: publishEvent(LedgerDomainEvent TRANSACTION_POSTED)
        S-->>C: 201 Created (TransactionResponse)
        Note over E: Despacho webhook ocurre solo AFTER_COMMIT
    end
```

### 3.2 Resolución de Tasas FX con Caché Redis, Resilience4j y Fallback DB

```mermaid
sequenceDiagram
    participant S as FxService
    participant R as Redis (Upstash TLS)
    participant CB as FxRateClient (Resilience4j)
    participant Ext as open.er-api.com
    participant DB as PostgreSQL (exchange_rates)
    participant M as LedgerMetrics

    S->>R: GET fx:<BASE>:<QUOTE>
    alt Cache hit en Redis
        R-->>S: CachedFxRate
        S-->>S: retorna stale = false
    else Cache miss o Redis caído (WARN)
        S->>CB: fetchLatestRatesAsync(base)
        Note over CB: @TimeLimiter -> @Retry -> @CircuitBreaker
        CB->>Ext: GET /v6/latest/{base}
        alt Respuesta 2xx válida
            Ext-->>CB: Map<Currency, BigDecimal>
            CB-->>S: Tasas frescas (escala 8, HALF_EVEN)
            S->>DB: INSERT snapshots en exchange_rates
            S->>R: SET fx:<BASE>:<QUOTE> (TTL 30m)
            S-->>S: retorna stale = false
        else Timeout / Error HTTP / Circuit OPEN
            CB-->>S: Exception / CallNotPermittedException
            S->>M: increment ledgerflow.fx.fallback.total
            S->>DB: SELECT última tasa válida (ORDER BY fetched_at DESC)
            DB-->>S: ExchangeRate (SEED_FALLBACK o último snapshot)
            S-->>S: retorna stale = true
        end
    end
```

### 3.3 Emisión `AFTER_COMMIT` de Webhooks Firmados HMAC-SHA256 y Reintentos

```mermaid
sequenceDiagram
    participant Tx as Transacción DB (Commit)
    participant L as WebhookEventListener (@Async)
    participant D as WebhookDeliveryService
    participant K as WebhookCryptoService
    participant DB as PostgreSQL
    participant WH as Receptor Webhook
    participant J as WebhookRetryScheduler (@Scheduled)

    Tx-->>L: LedgerDomainEvent (AFTER_COMMIT)
    L->>D: dispatchEvent(event)
    D->>DB: Buscar endpoints activos suscritos
    D->>DB: INSERT webhook_deliveries (PENDING)
    D->>K: decryptSecret(AES-256-GCM)
    K-->>D: plaintext whsec_...
    D->>K: signPayload(secret, timestamp, rawJsonBody)
    K-->>D: X-LedgerFlow-Signature: sha256=<hmac_hex>
    D->>WH: POST payload + headers firmados
    alt HTTP 2xx
        WH-->>D: 200 OK
        D->>DB: UPDATE status = DELIVERED, next_retry_at = NULL
    else Error / Timeout / 5xx
        WH-->>D: 500 / Exception
        D->>DB: UPDATE status = FAILED, attempt_count++, next_retry_at = now + base*2^(n-1)
        loop Cada retry-poll-ms (hasta 5 intentos)
            J->>DB: Buscar FAILED con attempt_count < 5 y next_retry_at <= now
            J->>D: attemptDelivery(deliveryId)
        end
    end
```

---

## 4. Architecture Decision Records (ADRs)

- [ADR-001: Ledger inmutable de partida doble con `BigDecimal`](adr/001-double-entry-append-only-ledger.md)
- [ADR-002: Idempotencia SHA-256 y bloqueo pesimista ordenado](adr/002-idempotency-and-pessimistic-locking.md)
- [ADR-003: Cliente FX resiliente y degradación elegante de Redis](adr/003-resilient-fx-and-graceful-redis.md)
