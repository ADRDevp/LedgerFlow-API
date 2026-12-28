<div align="center">

# LedgerFlow API

**API backend 100 % Java 21 + Spring Boot de arquitectura financiera: motor contable multi-moneda de partida doble, idempotencia SHA-256, concurrencia segura, FX resiliente y webhooks firmados HMAC-SHA256.**

![Java 21](https://img.shields.io/badge/Java-21_LTS-ED8B00?style=for-the-badge&logo=openjdk&logoColor=white)
![Spring Boot](https://img.shields.io/badge/Spring_Boot-3.5.16-6DB33F?style=for-the-badge&logo=springboot&logoColor=white)
![Spring Security](https://img.shields.io/badge/Spring_Security-6-6DB33F?style=for-the-badge&logo=springsecurity&logoColor=white)
![PostgreSQL](https://img.shields.io/badge/PostgreSQL-16-4169E1?style=for-the-badge&logo=postgresql&logoColor=white)
![Flyway](https://img.shields.io/badge/Flyway-Migrations-CC0200?style=for-the-badge&logo=flyway&logoColor=white)
![Redis](https://img.shields.io/badge/Redis-Upstash_TLS-DC382D?style=for-the-badge&logo=redis&logoColor=white)
![Resilience4j](https://img.shields.io/badge/Resilience4j-CircuitBreaker-009688?style=for-the-badge)
![OpenAPI 3](https://img.shields.io/badge/OpenAPI_3-Swagger_UI-85EA2D?style=for-the-badge&logo=swagger&logoColor=black)
![Prometheus](https://img.shields.io/badge/Prometheus-Micrometer-E6522C?style=for-the-badge&logo=prometheus&logoColor=white)
![Docker](https://img.shields.io/badge/Docker-Multi--Stage-2496ED?style=for-the-badge&logo=docker&logoColor=white)
![GitHub Actions](https://img.shields.io/badge/GitHub_Actions-CI-2088FF?style=for-the-badge&logo=githubactions&logoColor=white)

</div>

---

## Enlaces y Acceso Interactivo

| Recurso | Referencia |
|---|---|
| **Repositorio GitHub** | https://github.com/ADRDevp/LedgerFlow |
| **Swagger UI (punto de entrada)** | Local: `http://localhost:8080/swagger-ui.html` (la raíz `/` redirige automáticamente) · Producción en Render: `/swagger-ui.html` _(en plan gratuito puede tardar ~30–60 s en despertar tras inactividad)_ |
| **Especificación OpenAPI 3** | `/v3/api-docs` |
| **Colección Postman** | [docs/LedgerFlow.postman_collection.json](docs/LedgerFlow.postman_collection.json) |
| **Arquitectura y Diagramas** | [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) |
| **ADRs** | [docs/adr/](docs/adr/) |
| **Guía de Despliegue (Neon + Upstash + Render)** | [docs/DEPLOYMENT.md](docs/DEPLOYMENT.md) |

### Acceso para Evaluadores

- **Registro público `USER`:** abierto desde **Swagger UI** (`POST /api/v1/auth/register`) o Postman. Cualquier campo `role` enviado es ignorado; siempre se asigna `USER`. Permite crear cuentas (`USD`, `EUR`, `DOP`), probar depósitos sandbox, transferencias `FX_TRANSFER`, replay/conflicto de `Idempotency-Key`, consultas FX y webhooks firmados.
- **Credenciales `AUDITOR` / `ADMIN`:** por seguridad no se publican en el repositorio. Para probar `/api/v1/audit/**`, `/api/v1/admin/**`, reversiones `REVERSAL` o `/actuator/prometheus`, escribe a **magabriel1604@gmail.com** o contáctame en [LinkedIn](https://linkedin.com/in/gabriel-mejia-acosta-7258962aa).

---

## Arquitectura

La arquitectura completa (diagrama de componentes, `erDiagram` y 3 diagramas de secuencia para `FX_TRANSFER`, resolución FX resiliente y webhooks `AFTER_COMMIT`) está documentada en **[docs/ARCHITECTURE.md](docs/ARCHITECTURE.md)**.

Decisiones de diseño registradas en **[docs/adr/](docs/adr/)**:
- [ADR-001: Ledger inmutable de partida doble con `BigDecimal`](docs/adr/001-double-entry-append-only-ledger.md)
- [ADR-002: Idempotencia SHA-256 y bloqueo pesimista ordenado](docs/adr/002-idempotency-and-pessimistic-locking.md)
- [ADR-003: Cliente FX resiliente y degradación elegante de Redis](docs/adr/003-resilient-fx-and-graceful-redis.md)

---

## Decisiones Técnicas Clave

- **Partida doble *append-only*:** Cada operación genera 2 asientos (`DEBIT` y `CREDIT`) en `ledger_entries`, protegidos con `@Immutable` y triggers PL/pgSQL (`V3__ledger_entries_immutability.sql`) en PostgreSQL. Las reversiones crean asientos inversos `REVERSAL` sin modificar ni borrar historia.
- **Precisión monetaria exacta:** Exclusivamente `BigDecimal` con `RoundingMode.HALF_EVEN` (escala `4` almacenamiento, `2` visualización, `8` tasas FX).
- **Concurrencia sin *deadlocks*:** `@Lock(LockModeType.PESSIMISTIC_WRITE)` ordenando siempre las cuentas por `account.id` ascendente dentro de `@Transactional`. Validado con 8 hilos concurrentes en `ConcurrencyIntegrationTest`.
- **Idempotencia obligatoria (`Idempotency-Key`):** Hash SHA-256 del payload canónico almacenado en `idempotency_keys`; mismo hash devuelve replay exacto, hash distinto responde `409 Conflict`.
- **Resiliencia FX y Redis:** Caché Redis (`fx:<BASE>:<QUOTE>`) → API externa protegida con Resilience4j (`@TimeLimiter`, `@Retry`, `@CircuitBreaker`) → fallback a PostgreSQL marcado `stale: true`. `RedisUrlNormalizer` convierte automáticamente `redis://*.upstash.io` a `rediss://` TLS y degrada limpiamente si Redis no responde.
- **Errores RFC 7807 (`ProblemDetail`):** Respuestas uniformes (`400`, `401`, `403`, `404`, `409`, `422`, `429`) con `code`, `instance`, `timestamp` y `errors` para `@Valid`.

---

## Seguridad

- **JWT stateless HS256** con rotación de `refresh_tokens` (solo se almacena hash SHA-256 en DB) y detección de reúso que revoca sesiones activas del usuario.
- **RBAC estricto:** `USER`, `AUDITOR` y `ADMIN` con `@EnableMethodSecurity` y `ADMIN` provisionado exclusivamente por variables de entorno (`AdminSeeder`).
- **Rate limiting:** `15 req/min` por IP en `/api/v1/auth/**` y `100 req/min` por usuario/IP en `/api/v1/**` (Redis con fallback automático en memoria), respondiendo `429 ProblemDetail` + `Retry-After`.
- **Webhooks salientes firmados:** `HMAC-SHA256` (`X-LedgerFlow-Signature: sha256=<hmac_hex>`, `X-LedgerFlow-Timestamp`), secreto devuelto una sola vez y cifrado en DB con **AES-256-GCM** (`WEBHOOK_ENCRYPTION_KEY`), y validador anti-SSRF que bloquea IPs privadas/loopback/link-local/CGNAT en producción.
- **Exportación CSV segura:** neutralización de *CSV formula injection* (`=`, `+`, `-`, `@`, `\t`).

---

## Observabilidad

- **Health checks:** `GET /api/v1/health` (estado de PostgreSQL, Redis y FX + conteo de tasas `SEED_FALLBACK`) y `GET /actuator/health` (públicos).
- **Métricas Prometheus (`GET /actuator/prometheus`, solo `ADMIN`):**
  - `ledgerflow.transactions.total` (`type`, `status`, `currency`)
  - `ledgerflow.fx.fallback.total` (`reason`)
  - `ledgerflow.webhooks.delivery.total` (`status`)
- **Trazabilidad:** `X-Correlation-Id` propagado/generado en cada petición y enlazado a `MDC` (`correlationId`) en los logs estructurados.
- **Auditoría:** `GET /api/v1/audit/logs` (`AUDITOR` / `ADMIN`) paginado y filtrable.

---

## Ejecución Local (Docker en WSL + PowerShell)

### 1. Configurar variables de entorno y levantar PostgreSQL / Redis

```powershell
Copy-Item .env.example .env
docker compose up -d
```

Puertos locales:
- **PostgreSQL 16:** `localhost:5434` (`ledgerflow`)
- **Redis 7:** `localhost:6381`

### 2. Ejecutar suite completa de pruebas y empaquetado (Java 21)

```powershell
./mvnw.cmd -B clean verify
```

### 3. Iniciar la API en perfil `dev`

```powershell
./mvnw.cmd spring-boot:run
```

Abre **http://localhost:8080/** (redirige automáticamente a Swagger UI) y sigue los 4 pasos de la guía rápida para probar la API. También puedes importar [`docs/LedgerFlow.postman_collection.json`](docs/LedgerFlow.postman_collection.json) en Postman.
