-- Case 1: which transfer events actually reached Kafka. The lab auditor
-- consumes finflow.transfer.completed in its own consumer group and records
-- each transaction it hears about; a transfer without a receipt (and without
-- an outbox row still waiting to be published) is a lost event.
CREATE TABLE event_receipts (
    transaction_id UUID        PRIMARY KEY,
    event_id       UUID        NOT NULL,
    received_at    TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- When the auditor first ran: older transfers were never audited.
CREATE TABLE auditor_state (
    id         INTEGER     PRIMARY KEY DEFAULT 1 CHECK (id = 1),
    started_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
