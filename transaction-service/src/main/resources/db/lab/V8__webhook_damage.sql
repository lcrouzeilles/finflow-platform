-- Case 8: bank notifications the lab let through that production rejects.
CREATE TABLE forged_webhooks (
    id          BIGSERIAL    PRIMARY KEY,
    reason      VARCHAR(500) NOT NULL,
    accepted_at TIMESTAMPTZ  NOT NULL DEFAULT now()
);

-- Sagas a notification moved out of a final state (COMPLETED or FAILED).
CREATE TABLE status_regressions (
    id                   BIGSERIAL   PRIMARY KEY,
    external_transfer_id UUID        NOT NULL,
    from_state           VARCHAR(20) NOT NULL,
    to_state             VARCHAR(20) NOT NULL,
    regressed_at         TIMESTAMPTZ NOT NULL DEFAULT now()
);
