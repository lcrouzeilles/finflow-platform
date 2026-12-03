-- Case 3: every refund a saga compensation made. More than one row for an
-- external transfer is a double refund.
CREATE TABLE refund_log (
    id                   BIGSERIAL      PRIMARY KEY,
    external_transfer_id UUID           NOT NULL,
    amount               NUMERIC(19, 4) NOT NULL,
    refunded_at          TIMESTAMPTZ    NOT NULL DEFAULT now()
);

CREATE INDEX idx_refund_log_transfer ON refund_log (external_transfer_id);
