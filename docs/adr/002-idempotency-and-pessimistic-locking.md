# ADR-002: Idempotencia SHA-256 y bloqueo pesimista ordenado

- **Estado:** Aceptado
- **Fecha:** 2026-12-28

## Contexto

Reintentos de red o dobles envíos del cliente no deben debitar dos veces una cuenta (*double-spending*). Asimismo, transferencias simultáneas opuestas (`A -> B` y `B -> A`) pueden causar *deadlocks* si adquieren locks en distinto orden.

## Decisión

1. Todas las mutaciones monetarias (`POST /api/v1/transactions/**`) exigen la cabecera `Idempotency-Key` (máx. 128 caracteres), única por `(idempotency_key, user_id)` en la tabla `idempotency_keys`.
2. Se calcula el hash **SHA-256** del payload canónico (claves ordenadas):
   - Misma clave + mismo hash → devuelve exactamente la respuesta almacenada (`response_status` + `response_body`) sin mover fondos nuevamente.
   - Misma clave + hash distinto → responde `409 Conflict` (`IDEMPOTENCY_CONFLICT`).
3. Antes de validar saldo o actualizar balances dentro de `@Transactional`, ambas cuentas involucradas se bloquean con `@Lock(LockModeType.PESSIMISTIC_WRITE)` **siempre ordenadas por `account.id` ascendente**.
4. Los DTOs de respuesta normalizan la escala `BigDecimal` en su constructor compacto para evitar diferencias de formato JSON (`500.0` vs `500.00`) durante el replay desde `JSONB`.

## Consecuencias

- **Positivas:** Prevención determinística de *deadlocks*, *double-spending* y reintentos seguros para clientes HTTP. Validado con 8 hilos concurrentes en `ConcurrencyIntegrationTest`.
- **Compromisos:** Contención serializada en cuentas altamente concurridas y necesidad de almacenar `idempotency_keys` con TTL de 24 horas.
