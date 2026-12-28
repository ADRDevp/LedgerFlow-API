<div align="center">

# LedgerFlow API

**Motor contable multi-moneda de partida doble con idempotencia, concurrencia segura, FX resiliente y webhooks firmados HMAC-SHA256.**

![Java 21](https://img.shields.io/badge/Java-21_LTS-ED8B00?style=for-the-badge&logo=openjdk&logoColor=white)
![Spring Boot](https://img.shields.io/badge/Spring_Boot-3.5.16-6DB33F?style=for-the-badge&logo=springboot&logoColor=white)
![PostgreSQL](https://img.shields.io/badge/PostgreSQL-16-4169E1?style=for-the-badge&logo=postgresql&logoColor=white)
![Flyway](https://img.shields.io/badge/Flyway-Migrations-CC0200?style=for-the-badge&logo=flyway&logoColor=white)
![Redis](https://img.shields.io/badge/Redis-Upstash_TLS-DC382D?style=for-the-badge&logo=redis&logoColor=white)
![Resilience4j](https://img.shields.io/badge/Resilience4j-CircuitBreaker-009688?style=for-the-badge)
![OpenAPI 3](https://img.shields.io/badge/OpenAPI_3-Swagger_UI-85EA2D?style=for-the-badge&logo=swagger&logoColor=black)
![Docker](https://img.shields.io/badge/Docker-Multi--Stage-2496ED?style=for-the-badge&logo=docker&logoColor=white)
![GitHub Actions](https://img.shields.io/badge/GitHub_Actions-CI-2088FF?style=for-the-badge&logo=githubactions&logoColor=white)

</div>

---

## Enlaces del Proyecto

| Recurso | URL |
|---|---|
| **Live API** | _Pendiente de despliegue en Render (`https://<tu-servicio>.onrender.com`)_ |
| **Swagger UI (OpenAPI 3)** | _Pendiente de despliegue (`https://<tu-servicio>.onrender.com/swagger-ui.html`)_ |
| **Repositorio GitHub** | https://github.com/ADRDevp/LedgerFlow |
| **Video Demo** | _Pendiente de publicación_ |
| **Guía de Despliegue** | [docs/DEPLOYMENT.md](docs/DEPLOYMENT.md) |
| **Colección Postman** | [docs/LedgerFlow.postman_collection.json](docs/LedgerFlow.postman_collection.json) |

---

## Acceso de Prueba y Seguridad

- **Cuentas `USER`:** Cualquier visitante puede registrar su propia cuenta desde **Swagger UI** (`POST /api/v1/auth/register`) o **Postman** para crear cuentas (`USD`, `EUR`, `DOP`), probar depósitos sandbox, transferencias, conversiones FX, idempotencia y webhooks salientes. Cualquier campo `role` enviado en el registro es ignorado (siempre se asigna `USER`).
- **Credenciales `ADMIN` / `AUDITOR`:** Por seguridad no se publican credenciales privilegiadas en el repositorio. Para solicitar acceso de evaluación a endpoints de auditoría, métricas o reversiones, escribe a **magabriel1604@gmail.com** o contáctame en [LinkedIn](https://linkedin.com/in/gabriel-mejia-acosta-7258962aa).

---

## Arquitectura

```mermaid
flowchart LR
    Client["Cliente / Swagger UI / Postman"] -->|"HTTPS + JWT + Idempotency-Key"| API["LedgerFlow API (Spring Boot 3.5 / Java 21)"]
    API -->|"JPA + Flyway + PESSIMISTIC_WRITE"| PG["Neon PostgreSQL 16 (Ledger Inmutable)"]
    API -->|"TLS rediss:// (Caché FX + Rate Limit)"| Redis["Upstash Redis"]
    API -->|"Resilience4j (CB + Retry + TimeLimiter)"| FX["External FX REST API (open.er-api.com)"]
    API -.->|"AFTER_COMMIT + @Async + HMAC-SHA256"| WH["Webhooks Salientes (Reintentos Backoff)"]
```

---

## Decisiones Técnicas Clave

- **Partida doble inmutable (append-only):** Cada operación (`DEPOSIT`, `WITHDRAWAL`, `TRANSFER`, `FX_TRANSFER`, `REVERSAL`) inserta 2 asientos (`DEBIT` y `CREDIT`) en `ledger_entries`. En PostgreSQL, triggers PL/pgSQL (`V3__ledger_entries_immutability.sql`) impiden `UPDATE` y `DELETE`; las reversiones siempre crean asientos compensatorios `REVERSAL`.
- **Precisión monetaria exacta:** Exclusivamente `BigDecimal` con `RoundingMode.HALF_EVEN` (escala `4` en almacenamiento, `2` en visualización y `8` para tasas FX). Cero `float` o `double`.
- **Concurrencia y prevención de *deadlocks*:** Bloqueo pesimista (`@Lock(LockModeType.PESSIMISTIC_WRITE)`) ordenando siempre las cuentas por `account.id` ascendente dentro de `@Transactional`, validado con 8 hilos simultáneos en `ConcurrencyIntegrationTest`.
- **Idempotencia obligatoria (`Idempotency-Key`):** Cabecera requerida en mutaciones monetarias con hash SHA-256 del payload canónico: replay exacto si coincide el hash, `409 Conflict` si difiere.
- **Autenticación JWT stateless y RBAC estricto:** HS256 access tokens, refresh tokens almacenados únicamente como hash SHA-256 con rotación y detección de reúso, y roles `USER`, `AUDITOR`, `ADMIN`.
- **Errores estandarizados RFC 7807 (`ProblemDetail`):** Respuestas consistentes con `type`, `title`, `status`, `detail`, `instance`, `code`, `timestamp` y lista `errors` para validaciones `@Valid`.
- **Degradación elegante de Redis y FX:** `RedisUrlNormalizer` soporta `redis://` local y actualiza automáticamente `*.upstash.io` a `rediss://` TLS. Si Redis cae, las tasas FX leen de PostgreSQL (`stale: true`) y el rate limiter pasa a contadores en memoria (`WARN`).
- **Webhooks seguros con HMAC-SHA256 y anti-SSRF:** Los secretos se devuelven una sola vez, se cifran en DB con **AES-256-GCM** (`WEBHOOK_ENCRYPTION_KEY`) y cada entrega se firma con `X-LedgerFlow-Signature: sha256=<hmac_hex>`. Se bloquean IPs privadas/loopback/link-local/CGNAT en producción (localhost permitido solo en `dev`/`test`).
- **Observabilidad y auditoría:** `X-Correlation-Id` en `MDC`, métricas Micrometer (`ledgerflow.transactions.total`, `ledgerflow.fx.fallback.total`, `ledgerflow.webhooks.delivery.total`), `/actuator/prometheus` restringido a `ADMIN`, logs paginados en `/api/v1/audit/logs` y exportación CSV con protección contra formula injection.

---

## Colección de Pruebas

Importa [`docs/LedgerFlow.postman_collection.json`](docs/LedgerFlow.postman_collection.json) en Postman. Incluye variables automáticas para ejecutar secuencialmente:

1. Health check (`/api/v1/health`)
2. Registro (`USER` forzado aunque se envíe `role: "ADMIN"`) → Login → `/auth/me`
3. Creación de cuentas `USD` y `DOP` → Depósito `500.00 USD`
4. Conversión FX preview → `FX_TRANSFER` (`100.00 USD → DOP`)
5. Replay idempotente (`201` cacheado) y conflicto de idempotencia (`409`)
6. Estado de cuenta paginado
7. Registro de webhook firmado → historial de entregas
8. Rotación de refresh token → Logout

---

## Ejecución Local (Docker en WSL + PowerShell)

### 1. Configurar variables de entorno y levantar PostgreSQL / Redis

```powershell
Copy-Item .env.example .env
docker compose up -d
```

Puertos locales (elegidos para evitar colisiones):
- **PostgreSQL 16:** `localhost:5434` (`ledgerflow`)
- **Redis 7:** `localhost:6381`

### 2. Ejecutar pruebas y empaquetado (Java 21)

```powershell
# Asegúrate de que JAVA_HOME apunte a un JDK 21+
./mvnw.cmd -B clean verify
```

### 3. Iniciar la API en perfil `dev`

```powershell
./mvnw.cmd spring-boot:run
```

- **Health Check:** http://localhost:8080/api/v1/health
- **Swagger UI:** http://localhost:8080/swagger-ui.html
- **OpenAPI JSON:** http://localhost:8080/v3/api-docs
