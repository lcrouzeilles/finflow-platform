-- Optimistic locking for accounts: every update increments the version, so
-- a writer that read an older version fails instead of overwriting.
ALTER TABLE accounts
    ADD COLUMN version BIGINT NOT NULL DEFAULT 0;

-- Withdrawals: money leaves to outside the system, so there is no
-- destination account. Transfers and deposits still require one.
ALTER TABLE transactions
    ALTER COLUMN destination_account_id DROP NOT NULL;

ALTER TABLE transactions
    ADD CONSTRAINT ck_transactions_destination_unless_withdrawal
        CHECK (type = 'WITHDRAWAL' OR destination_account_id IS NOT NULL);

ALTER TABLE transactions
    ADD CONSTRAINT ck_transactions_withdrawal_has_source
        CHECK (type <> 'WITHDRAWAL' OR source_account_id IS NOT NULL);
