-- Transfers to another bank, run as an orchestrated saga:
--   DEBITED -> PAYOUT_REQUESTED -> COMPLETED
--                              \-> COMPENSATING -> FAILED (money refunded)
-- The debit is a local transaction in this service; the payout happens in
-- the external bank, so there is no transaction spanning both. If the bank
-- rejects the payout the saga compensates with a refund, a new journal,
-- never a rollback.
--
-- refunded_amount records the compensation in the same transaction that
-- moves the saga to FAILED, so a retried compensation cannot refund twice.
CREATE TABLE external_transfers (
    id                  UUID           PRIMARY KEY,
    owner_id            UUID           NOT NULL,
    source_account_id   UUID           NOT NULL REFERENCES accounts (id),
    amount              NUMERIC(19, 4) NOT NULL CHECK (amount > 0),
    currency            VARCHAR(3)     NOT NULL,
    beneficiary_bank    VARCHAR(100)   NOT NULL,
    beneficiary_account VARCHAR(100)   NOT NULL,
    idempotency_key     VARCHAR(100)   NOT NULL,
    state               VARCHAR(20)    NOT NULL,
    failure_reason      VARCHAR(500),
    bank_reference      VARCHAR(100),
    refunded_amount     NUMERIC(19, 4) NOT NULL DEFAULT 0,
    attempts            INTEGER        NOT NULL DEFAULT 0,
    next_attempt_at     TIMESTAMPTZ    NOT NULL,
    created_at          TIMESTAMPTZ    NOT NULL,
    updated_at          TIMESTAMPTZ    NOT NULL,
    CONSTRAINT uk_external_transfers_owner_key UNIQUE (owner_id, idempotency_key),
    CONSTRAINT ck_external_transfers_state CHECK (state IN
        ('DEBITED', 'PAYOUT_REQUESTED', 'COMPLETED', 'COMPENSATING', 'FAILED'))
);

-- The orchestrator's work queue: sagas with a step to run.
CREATE INDEX idx_external_transfers_pending
    ON external_transfers (next_attempt_at)
    WHERE state IN ('DEBITED', 'COMPENSATING');
