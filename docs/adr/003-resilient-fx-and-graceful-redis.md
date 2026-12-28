# ADR-003: Cliente FX resiliente y degradación elegante de Redis

- **Estado:** Aceptado
- **Fecha:** 2026-12-28

## Contexto

Las APIs externas de tasas de cambio y los servicios Redis en la nube pueden presentar latencias, cortes temporales o límites de cuota. La plataforma debe seguir operando sin caerse ante fallos de dependencias secundarias.

## Decisión

1. **Orden de resolución FX:**
   - Caché Redis (`fx:<BASE>:<QUOTE>`, TTL configurable de 30 minutos).
   - REST API externa (`open.er-api.com`) con timeouts explícitos (`connect: 2.5s`, `read: 3.5s`) protegida por **Resilience4j** (`@TimeLimiter`, `@Retry` con backoff exponencial y `@CircuitBreaker`). Cada consulta exitosa persiste snapshots en `exchange_rates` y actualiza Redis.
   - Si la API externa falla o el circuit breaker se abre, se devuelve la última tasa válida de PostgreSQL marcada con **`stale: true`** y se incrementa la métrica `ledgerflow.fx.fallback.total`.
2. **Soporte Upstash TLS y degradación de Redis:**
   - `RedisUrlNormalizer` aplica `.trim()` y actualiza automáticamente `redis://*.upstash.io` a `rediss://` habilitando SSL/TLS en Lettuce.
   - Cualquier error de Redis en caché FX o rate limiting se captura, registra `WARN` y degrada limpiamente (lectura directa de PostgreSQL para FX; contadores en memoria por ventana de 60 s para rate limiting).
3. **Respaldo offline desde el primer arranque:** `V2__seed_fx_fallback_rates.sql` siembra 14 tasas `SEED_FALLBACK`.

## Consecuencias

- **Positivas:** Alta disponibilidad para consultas FX, `FX_TRANSFER` y autenticación incluso sin Redis ni internet.
- **Compromisos:** Bajo fallo externo, las conversiones FX operan con tasas potencialmente desactualizadas (`stale: true` explícito para transparencia del consumidor) y el rate limiting en memoria es local por instancia.
