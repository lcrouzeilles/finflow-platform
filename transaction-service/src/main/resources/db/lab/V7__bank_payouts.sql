-- Case 2: every payout the fake bank paid, and the key it was paid under.
-- One external transfer paid under two keys was paid twice.
CREATE TABLE bank_payouts (
    id                   BIGSERIAL    PRIMARY KEY,
    external_transfer_id UUID         NOT NULL,
    idempotency_key      VARCHAR(100) NOT NULL,
    paid_at              TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE INDEX idx_bank_payouts_transfer ON bank_payouts (external_transfer_id);
