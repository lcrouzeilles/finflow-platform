-- API idempotency (Idempotency-Key header), per owner: a key is claimed
-- before the operation runs (IN_PROGRESS) and stores the response once it
-- succeeds (COMPLETED), so a retry gets the original response instead of a
-- second operation. request_hash detects a key reused with another body.
CREATE TABLE idempotency_keys (
    owner_id        UUID         NOT NULL,
    idempotency_key VARCHAR(100) NOT NULL,
    request_hash    VARCHAR(64)  NOT NULL,
    status          VARCHAR(20)  NOT NULL,
    response_status INTEGER,
    response_body   TEXT,
    created_at      TIMESTAMPTZ  NOT NULL,
    updated_at      TIMESTAMPTZ  NOT NULL,
    PRIMARY KEY (owner_id, idempotency_key),
    CONSTRAINT ck_idempotency_keys_status CHECK (status IN ('IN_PROGRESS', 'COMPLETED'))
);

-- Retention clean-up scans by age.
CREATE INDEX idx_idempotency_keys_created_at ON idempotency_keys (created_at);
