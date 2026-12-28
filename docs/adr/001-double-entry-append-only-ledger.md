# ADR-001: Ledger inmutable de partida doble con `BigDecimal`

- **Estado:** Aceptado
- **Fecha:** 2026-12-28

## Contexto

En sistemas financieros, mutar saldos directamente o editar/borrar asientos históricos destruye la trazabilidad contable y dificulta la auditoría. Además, el uso de tipos de punto flotante (`float`/`double`) introduce errores de precisión binaria inaceptables para dinero.

## Decisión

1. Cada operación monetaria (`DEPOSIT`, `WITHDRAWAL`, `TRANSFER`, `FX_TRANSFER`, `REVERSAL`) crea un registro en `transactions` y **exactamente dos asientos** en `ledger_entries` (`DEBIT` y `CREDIT`).
2. `ledger_entries` es estrictamente *append-only*: la entidad JPA está anotada con `@Immutable` y en PostgreSQL se aplican triggers PL/pgSQL (`V3__ledger_entries_immutability.sql`) que rechazan cualquier `UPDATE` o `DELETE`.
3. Las correcciones/reversiones crean una nueva transacción `REVERSAL` con asientos inversos y actualizan solo `transactions.status = 'REVERSED'`.
4. Todos los cálculos usan exclusivamente `BigDecimal` con `RoundingMode.HALF_EVEN` (escala `4` en almacenamiento, `2` en visualización y `8` para tasas FX).
5. Se mantienen cuentas internas de tesorería (`LF-SYS-USD`, `LF-SYS-EUR`, `LF-SYS-DOP`) para que depósitos y retiros también respeten partida doble y el constraint `CHECK (balance >= 0)`.

## Consecuencias

- **Positivas:** Auditoría verificable, integridad garantizada a nivel de motor de base de datos y cero errores de redondeo binario.
- **Compromisos:** Mayor volumen de inserciones (2 filas por transacción) y prohibición de eliminar registros históricos directamente.
