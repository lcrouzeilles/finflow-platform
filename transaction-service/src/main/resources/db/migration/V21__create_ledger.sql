-- Double-entry ledger. Every movement of money is a journal of two or more
-- entries whose debits equal their credits, so money is never created or
-- destroyed, only moved, and every balance can be explained line by line.
--
-- Customer accounts are liabilities of FinFlow: a credit raises the
-- balance, a debit lowers it, so balance = credits - debits.
-- accounts.balance is kept as a cached balance for fast reads; the ledger
-- is the source of truth and a reconciliation job compares the two.
--
-- System accounts stand for money outside the customers:
--   STRIPE_CLEARING          card money collected by Stripe (deposits)
--   WITHDRAWALS_PAYABLE      money owed out for withdrawals
--   EXTERNAL_BANK_CLEARING   money in flight to other banks (payouts)
--   MANUAL_ADJUSTMENTS       corrections made by an operator
CREATE TABLE journal_entries (
    id             UUID          PRIMARY KEY,
    journal_id     UUID          NOT NULL,
    account_id     UUID          REFERENCES accounts (id),
    system_account VARCHAR(40),
    direction      VARCHAR(6)    NOT NULL,
    amount         NUMERIC(19, 4) NOT NULL,
    currency       VARCHAR(3)    NOT NULL,
    created_at     TIMESTAMPTZ   NOT NULL,
    CONSTRAINT ck_journal_entries_one_account
        CHECK ((account_id IS NULL) <> (system_account IS NULL)),
    CONSTRAINT ck_journal_entries_direction CHECK (direction IN ('DEBIT', 'CREDIT')),
    CONSTRAINT ck_journal_entries_amount CHECK (amount > 0)
);

CREATE INDEX idx_journal_entries_journal_id ON journal_entries (journal_id);
CREATE INDEX idx_journal_entries_account_id ON journal_entries (account_id) WHERE account_id IS NOT NULL;

-- Backfill: one journal per completed ledger transaction, with the
-- transaction id as the journal id.
INSERT INTO journal_entries (id, journal_id, account_id, system_account, direction, amount, currency, created_at)
SELECT gen_random_uuid(), t.id, e.account_id, e.system_account, e.direction, t.amount, t.currency, t.created_at
  FROM transactions t
 CROSS JOIN LATERAL (VALUES
        -- debit side
        (CASE WHEN t.type = 'DEPOSIT' THEN NULL ELSE t.source_account_id END,
         CASE WHEN t.type = 'DEPOSIT' THEN 'STRIPE_CLEARING' END,
         'DEBIT'),
        -- credit side
        (CASE WHEN t.type = 'WITHDRAWAL' THEN NULL ELSE t.destination_account_id END,
         CASE WHEN t.type = 'WITHDRAWAL' THEN 'WITHDRAWALS_PAYABLE' END,
         'CREDIT')
       ) AS e (account_id, system_account, direction)
 WHERE t.status = 'COMPLETED';

-- Who corrected what and why: every manual adjustment is a journal (never
-- an UPDATE of the balance), and this row records its reason and author.
CREATE TABLE ledger_adjustments (
    journal_id UUID           PRIMARY KEY,
    account_id UUID           NOT NULL REFERENCES accounts (id),
    amount     NUMERIC(19, 4) NOT NULL,
    reason     VARCHAR(500)   NOT NULL,
    operator   VARCHAR(200)   NOT NULL,
    created_at TIMESTAMPTZ    NOT NULL
);

-- Accounts whose cached balance disagrees with the ledger, found by the
-- reconciliation job. Open while the difference lasts; the job removes the
-- row once the two agree again. Never corrected automatically.
CREATE TABLE ledger_discrepancies (
    account_id        UUID           PRIMARY KEY REFERENCES accounts (id),
    balance           NUMERIC(19, 4) NOT NULL,
    ledger_balance    NUMERIC(19, 4) NOT NULL,
    difference        NUMERIC(19, 4) NOT NULL,
    first_detected_at TIMESTAMPTZ    NOT NULL,
    last_checked_at   TIMESTAMPTZ    NOT NULL
);
