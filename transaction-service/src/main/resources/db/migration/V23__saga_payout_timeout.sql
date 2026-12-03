-- A saga waiting for its payout's answer is also due work: when the answer
-- does not arrive in time (the command went to the dead letter topic, or
-- the payout service was down), the orchestrator sends the command again.
-- The bank deduplicates by the saga's id, so resending cannot pay twice.
DROP INDEX idx_external_transfers_pending;

CREATE INDEX idx_external_transfers_pending
    ON external_transfers (next_attempt_at)
    WHERE state IN ('DEBITED', 'PAYOUT_REQUESTED', 'COMPENSATING');
