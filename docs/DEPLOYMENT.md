# Guía de Despliegue — LedgerFlow API (Neon + Upstash + Render)

Esta guía describe cómo desplegar **LedgerFlow API** en producción gratuita usando **Neon** (PostgreSQL 16 serverless), **Upstash** (Redis serverless con TLS) y **Render** (Docker Web Service, 512 MB RAM).

---

## 1. Base de datos PostgreSQL en Neon

1. Crea un proyecto nuevo en [Neon](https://neon.tech) (región cercana a Render, ej. `us-east-1` / Virginia).
2. Copia la cadena de conexión **Connection string** (formato URI estándar):
   ```text
   postgresql://<user>:<password>@ep-example-123456.us-east-1.aws.neon.tech/neondb?sslmode=require
   ```
3. **No necesitas convertirla manualmente a JDBC.** Al arrancar, `DatabaseUrlEnvironmentPostProcessor` detecta `DATABASE_URL`, extrae usuario/contraseña (soportando caracteres URL-encoded) y genera automáticamente `jdbc:postgresql://...` preservando `sslmode=require`.
4. Flyway ejecutará automáticamente al iniciar:
   - `V1__init_schema.sql` (10 tablas normalizadas, FKs, CHECK constraints e índices)
   - `V2__seed_fx_fallback_rates.sql` (14 tasas de respaldo `SEED_FALLBACK`)
   - `db/postgresql-migration/V3__ledger_entries_immutability.sql` (triggers PL/pgSQL que bloquean `UPDATE`/`DELETE` en `ledger_entries`)

---

## 2. Caché y Rate Limiting en Upstash Redis

1. Crea una base de datos gratuita en [Upstash](https://upstash.com) (misma región `us-east-1`).
2. Copia la URL Redis TLS (`rediss://`):
   ```text
   rediss://default:<password>@<endpoint>.upstash.io:6379
   ```
3. `RedisUrlNormalizer` aplica `.trim()` y, si la URL contiene `.upstash.io` con esquema `redis://`, la actualiza automáticamente a `rediss://` activando SSL/TLS en Lettuce.
4. Si Redis llegara a estar temporalmente inaccesible, LedgerFlow API degrada con elegancia: las tasas FX caen a PostgreSQL (`stale: true`) y el rate limiter cambia automáticamente a contadores en memoria registrando `WARN` en logs.

---

## 3. Despliegue en Render usando Blueprint (`render.yaml`)

1. Sube este repositorio a GitHub.
2. En [Render](https://render.com), ve a **New → Blueprint** y selecciona el repositorio.
3. Render leerá [`render.yaml`](../render.yaml) y creará el servicio web Docker `ledgerflow-api` en plan `free` con:
   - `healthCheckPath: /api/v1/health`
   - Límites de memoria JVM configurados en el `Dockerfile` (`-XX:MaxRAMPercentage=65.0`, `-XX:+ExitOnOutOfMemoryError`) seguros para instancias de 512 MB RAM.
4. Completa las variables marcadas con `sync: false` en el panel de Render:

| Variable | Cómo generarla / valor |
|---|---|
| `DATABASE_URL` | URI `postgresql://...` copiada de Neon |
| `REDIS_URL` | URI `rediss://...` copiada de Upstash |
| `JWT_SECRET` | Secreto aleatorio ≥ 256 bits (32+ bytes). Ej. PowerShell: `[Convert]::ToBase64String((1..48 \| % { Get-Random -Max 256 }))` |
| `WEBHOOK_ENCRYPTION_KEY` | Secreto aleatorio ≥ 32 caracteres usado para derivar la clave AES-256-GCM que cifra los secretos de webhooks en DB |
| `ADMIN_EMAIL` | Correo del administrador inicial |
| `ADMIN_PASSWORD` | Contraseña fuerte (mínimo 8 caracteres, mayúscula, minúscula, número y símbolo) |

> **Nota sobre CORS:** Swagger UI se sirve desde el mismo origen del backend, por lo que no se requiere habilitar CORS por defecto. Si en algún momento necesitas consumir la API desde un cliente externo en navegador, puedes definir opcionalmente la variable `CORS_ALLOWED_ORIGINS` (lista separada por comas).

---

## 4. Creación segura del primer usuario `ADMIN`

- Nunca publiques credenciales reales en Git ni en `application.yml`.
- `AdminSeeder` lee `ADMIN_EMAIL` y `ADMIN_PASSWORD` exclusivamente desde variables de entorno al iniciar la aplicación:
  - Si ambos están presentes, crea o actualiza el usuario `ADMIN` con contraseña cifrada en BCrypt (nunca la imprime en logs).
  - Tras confirmar el arranque, puedes rotar la contraseña o eliminar `ADMIN_PASSWORD` del entorno si prefieres no mantenerla persistida en tiempo de ejecución (el usuario permanecerá en PostgreSQL).
- En perfil `prod`, `ledgerflow.webhook.allow-localhost` está en `false` (protección SSRF estricta) y `/actuator/prometheus` requiere `ROLE_ADMIN`.

---

## 5. Verificación post-despliegue

1. **Healthcheck público:**
   ```bash
   curl https://<tu-servicio>.onrender.com/api/v1/health
   ```
   Debe responder `200 OK` con `postgresql.status: "UP"`, `redis.status: "UP"` y `fx.status: "UP"` (o `"DEGRADED"` si el proveedor externo no responde, usando `SEED_FALLBACK`).
2. **Documentación interactiva:**
   - Swagger UI: `https://<tu-servicio>.onrender.com/swagger-ui.html`
   - OpenAPI JSON: `https://<tu-servicio>.onrender.com/v3/api-docs`
3. **Pruebas rápidas:** Importa [`docs/LedgerFlow.postman_collection.json`](LedgerFlow.postman_collection.json), ajusta `baseUrl` a la URL de Render y ejecuta el flujo completo.
