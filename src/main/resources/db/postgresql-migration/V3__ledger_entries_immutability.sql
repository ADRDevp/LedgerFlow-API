-- LedgerFlow API - PostgreSQL-specific append-only immutability enforcement for ledger_entries
-- Placed under db/postgresql-migration (sibling of db/migration) so H2-based isolated tests skip PL/pgSQL syntax.

CREATE OR REPLACE FUNCTION prevent_ledger_entries_mutation()
    RETURNS TRIGGER AS
$$
BEGIN
    RAISE EXCEPTION 'ledger_entries is append-only; % operations are forbidden', TG_OP;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_ledger_entries_no_update
    BEFORE UPDATE
    ON ledger_entries
    FOR EACH ROW
EXECUTE FUNCTION prevent_ledger_entries_mutation();

CREATE TRIGGER trg_ledger_entries_no_delete
    BEFORE DELETE
    ON ledger_entries
    FOR EACH ROW
EXECUTE FUNCTION prevent_ledger_entries_mutation();
