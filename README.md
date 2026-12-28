<div align="center">
  <h1>LedgerFlow API</h1>
  <p><strong>Motor Contable Multi-Moneda (Double-Entry Ledger), Transferencias Idempotentes y Gateway FX en Java 21 + Spring Boot</strong></p>

  <p>
    <a href="https://ledgerflow-api-3fdg.onrender.com/">
      <img src="https://img.shields.io/badge/Live_API_%2F_Swagger-ledgerflow--api.onrender.com-0284C7?style=for-the-badge&logo=swagger&logoColor=white" alt="Live API y Swagger UI" />
    </a>
    <a href="https://github.com/ADRDevp/LedgerFlow">
      <img src="https://img.shields.io/badge/Repositorio-GitHub-181717?style=for-the-badge&logo=github&logoColor=white" alt="Repositorio GitHub" />
    </a>
    <a href="./docs/ARCHITECTURE.md">
      <img src="https://img.shields.io/badge/Arquitectura-ADRs_%26_Mermaid-10B981?style=for-the-badge" alt="Arquitectura y ADRs" />
    </a>
  </p>

  <p>
    <img src="https://img.shields.io/badge/Java_21-ED8B00?style=flat-square&logo=openjdk&logoColor=white" alt="Java 21" />
    <img src="https://img.shields.io/badge/Spring_Boot-6DB33F?style=flat-square&logo=springboot&logoColor=white" alt="Spring Boot" />
    <img src="https://img.shields.io/badge/Spring_Security-6DB33F?style=flat-square&logo=springsecurity&logoColor=white" alt="Spring Security" />
    <img src="https://img.shields.io/badge/JWT-000000?style=flat-square&logo=jsonwebtokens&logoColor=white" alt="JWT" />
    <img src="https://img.shields.io/badge/PostgreSQL-316192?style=flat-square&logo=postgresql&logoColor=white" alt="PostgreSQL" />
    <img src="https://img.shields.io/badge/Flyway-CC0200?style=flat-square&logo=flyway&logoColor=white" alt="Flyway" />
    <img src="https://img.shields.io/badge/Redis-DC382D?style=flat-square&logo=redis&logoColor=white" alt="Redis" />
    <img src="https://img.shields.io/badge/Resilience4j-111827?style=flat-square" alt="Resilience4j" />
    <img src="https://img.shields.io/badge/OpenAPI_3-6BA539?style=flat-square&logo=openapiinitiative&logoColor=white" alt="OpenAPI 3" />
    <img src="https://img.shields.io/badge/Prometheus-E6522C?style=flat-square&logo=prometheus&logoColor=white" alt="Prometheus" />
    <img src="https://img.shields.io/badge/Docker-2496ED?style=flat-square&logo=docker&logoColor=white" alt="Docker" />
    <img src="https://img.shields.io/badge/GitHub_Actions-2088FF?style=flat-square&logo=githubactions&logoColor=white" alt="GitHub Actions" />
  </p>
</div>

---

### 🔗 Enlaces del Proyecto

- **API en Producción / Swagger UI:** [https://ledgerflow-api-3fdg.onrender.com/](https://ledgerflow-api-3fdg.onrender.com/) *(ruta directa: [`/swagger-ui.html`](https://ledgerflow-api-3fdg.onrender.com/swagger-ui.html))*
- **Health Check:** [https://ledgerflow-api-3fdg.onrender.com/api/v1/health](https://ledgerflow-api-3fdg.onrender.com/api/v1/health)
- **Especificación OpenAPI JSON:** [https://ledgerflow-api-3fdg.onrender.com/v3/api-docs](https://ledgerflow-api-3fdg.onrender.com/v3/api-docs)
- **Código Fuente:** [https://github.com/ADRDevp/LedgerFlow](https://github.com/ADRDevp/LedgerFlow)
- **Documentación de Arquitectura y ADRs:** [`docs/ARCHITECTURE.md`](./docs/ARCHITECTURE.md) · [`docs/adr/`](./docs/adr/)

> **Nota sobre cold start:** La API está alojada en una instancia gratuita de Render; tras unos minutos de inactividad, la primera petición puede tardar aproximadamente **30–60 segundos** en despertar.

---

### 🔐 Acceso de Prueba y Seguridad

- **Cuenta Cliente (`USER`):** Cualquier visitante puede registrar su propia cuenta desde **Swagger UI** en `POST /api/v1/auth/register` (el rol siempre se fuerza a `USER` en el servidor), iniciar sesión en `POST /api/v1/auth/login` y probar cuentas multi-moneda, depósitos, conversiones FX, idempotencia y webhooks.
- **Usuarios `AUDITOR` / `ADMIN`:** Por seguridad del entorno en producción, las credenciales privilegiadas no se publican en el repositorio. **Para solicitar acceso a `/api/v1/audit/**` y `/api/v1/admin/**`, por favor escríbeme:**
  - 📧 **Correo:** [magabriel1604@gmail.com](mailto:magabriel1604@gmail.com)
  - 💼 **LinkedIn:** [Gabriel Mejía Acosta](https://linkedin.com/in/gabriel-mejia-acosta-7258962aa)

---

### 🏗️ Arquitectura del Sistema

Proyecto **100 % backend** enfocado en arquitectura empresarial e integridad transaccional, utilizando **Swagger UI** como consola interactiva principal.

```mermaid
flowchart LR
    Client["Cliente REST / Swagger UI"]
    API["LedgerFlow API\n(Java 21 + Spring Boot)\nRender (Docker)"]
    PG[("PostgreSQL\nNeon + Flyway")]
    Redis[("Redis TLS\nUpstash")]
    FX["REST API Externa FX\n(Resilience4j)"]
    WH["Receptores Webhook\n(HMAC-SHA256)"]

    Client -->|REST JSON + JWT + Idempotency-Key| API
    API -->|Transacciones & Locks Ordenados| PG
    API -->|Caché FX & Rate Limiting| Redis
    API -->|Circuit Breaker + Retry + Fallback| FX
    API -->|AFTER_COMMIT + Retry Exponencial| WH
```

---

### 🧠 Decisiones Técnicas Clave

1. **Contabilidad de Partida Doble Inmutable:**
   - La tabla `ledger_entries` es *append-only* (`DEBIT` / `CREDIT`). Las reversiones generan un asiento inverso (`REVERSAL`) sin editar ni eliminar registros históricos.
   - Todo cálculo monetario utiliza `BigDecimal` con `RoundingMode.HALF_EVEN` (sin `float` ni `double`).
2. **Idempotencia y Control de Concurrencia:**
   - Las operaciones de escritura monetaria exigen la cabecera `Idempotency-Key`. El backend valida el hash SHA-256 del cuerpo: si la clave se repite con el mismo payload, devuelve la respuesta almacenada sin duplicar movimientos; si el payload cambia, responde `409 Conflict`.
   - Las transferencias aplican `@Lock(LockModeType.PESSIMISTIC_WRITE)` ordenando siempre por `account.id` ascendente para prevenir *deadlocks* y *double-spending*.
3. **Resiliencia FX y Degradación Elegante de Redis:**
   - El cliente REST externo de divisas (`USD`, `EUR`, `DOP`) está protegido con **Resilience4j** (`@CircuitBreaker` y `@Retry`), resolviendo tasas en orden: caché Redis (`rediss://`) → API externa → último snapshot en PostgreSQL (`stale: true`).
   - Si Redis no está disponible temporalmente, la API continúa operando sobre PostgreSQL registrando advertencias en logs.
4. **Seguridad, Errores y Webhooks:**
   - Autenticación stateless JWT (`HS256`) con rotación de refresh tokens (almacenados como hash SHA-256), RBAC (`USER`, `AUDITOR`, `ADMIN`), rate limiting y respuestas de error estandarizadas bajo **RFC 7807 (`ProblemDetail`)**.
   - Webhooks salientes emitidos tras `AFTER_COMMIT`, firmados con `HMAC-SHA256` (`X-LedgerFlow-Signature`), protección básica SSRF y reintentos exponenciales persistidos en `webhook_deliveries`.
5. **Observabilidad y Trazabilidad:**
   - `X-Correlation-Id` en `MDC`, métricas Prometheus vía Spring Boot Actuator (`/actuator/health`, `/actuator/prometheus`) y registro de auditoría en `audit_logs`.

---

### 🧪 Guía Rápida en Swagger UI (4 pasos)

1. Abre [https://ledgerflow-api-3fdg.onrender.com/](https://ledgerflow-api-3fdg.onrender.com/) y ejecuta `POST /api/v1/auth/register` para crear tu cuenta `USER`.
2. Ejecuta `POST /api/v1/auth/login` y copia el `accessToken`.
3. Pulsa **Authorize** (arriba a la derecha), pega el token **sin** el prefijo `Bearer ` y confirma.
4. Crea cuentas en `USD` y `DOP` (`POST /api/v1/accounts`), abona saldo (`POST /api/v1/transactions/deposits`), ejecuta una transferencia FX (`POST /api/v1/transactions/transfers`) con cabecera `Idempotency-Key`, reenvía la misma clave para verificar la respuesta cacheada y luego cambia el monto para comprobar el `409 Conflict`.

---

### 📂 Estructura del Repositorio

```text
LedgerFlow/
├── src/main/java/com/adrdevp/ledgerflow/ # Controllers, servicios, seguridad, FX, webhooks y config
├── src/main/resources/db/migration/      # Migraciones Flyway (V1__init_schema.sql, V2__seed_fx_fallback_rates.sql)
├── src/test/java/                        # Pruebas unitarias e integración (JUnit 5, Mockito, MockMvc)
├── docs/                                 # ARCHITECTURE.md, DEPLOYMENT.md y adr/
├── .github/workflows/ci.yml              # Pipeline CI (pruebas Maven + docker build)
├── docker-compose.yml                    # PostgreSQL 16 y Redis 7 para desarrollo local
├── Dockerfile                            # Build multi-stage optimizado para instancias de 512 MB RAM
└── render.yaml                           # Blueprint de despliegue en Render
```

---

### 🚀 Ejecución Local (WSL Docker + PowerShell)

1. **Clonar el repositorio:**
   ```powershell
   git clone [https://github.com/ADRDevp/LedgerFlow.git](https://github.com/ADRDevp/LedgerFlow.git)
   cd LedgerFlow
   ```
2. **Levantar PostgreSQL y Redis en Docker:**
   ```bash
   docker compose up -d
   ```
3. **Configurar variables de entorno:**
   Copia `.env.example` a `.env` y define tus claves locales (`JWT_SECRET`, `WEBHOOK_ENCRYPTION_KEY`, `DB_JDBC_URL` / `REDIS_URL` y, opcionalmente, `ADMIN_EMAIL` / `ADMIN_PASSWORD`).
4. **Ejecutar pruebas y levantar la API:**
   ```powershell
   mvn -B test
   mvn spring-boot:run
   ```
5. **Abrir Swagger UI local:** `http://localhost:8080/swagger-ui.html`