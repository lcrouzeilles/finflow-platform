-- Inbox for the external bank's webhooks (payout.paid, payout.returned).
-- A notification is recorded in the same transaction as its effect, under
-- its event id: a redelivered notification finds its row and does nothing.
CREATE TABLE bank_webhook_inbox (
    event_id     VARCHAR(100) PRIMARY KEY,
    event_type   VARCHAR(50)  NOT NULL,
    payout_id    UUID         NOT NULL,
    outcome      VARCHAR(20)  NOT NULL,
    received_at  TIMESTAMPTZ  NOT NULL
);
