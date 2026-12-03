-- Case 4: requests executed while api.idempotency-off ignored their
-- Idempotency-Key. A client key with more than one row is an operation the
-- client asked for once and the server performed several times.
CREATE TABLE idempotency_bypass (
    owner_id      UUID         NOT NULL,
    client_key    VARCHAR(100) NOT NULL,
    effective_key VARCHAR(100) NOT NULL PRIMARY KEY,
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE INDEX idx_idempotency_bypass_client_key ON idempotency_bypass (owner_id, client_key);
