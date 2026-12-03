-- Damage recorded as already seen. Data damage outlives the breakpoint that
-- caused it (a lost update stays in the balances), so after an exercise the
-- current values can be taken as the new zero; invariants then report only
-- damage done since. Deleting a row measures from scratch again.
CREATE TABLE invariant_baselines (
    name        VARCHAR(100) PRIMARY KEY,
    value       DOUBLE PRECISION NOT NULL,
    recorded_at TIMESTAMPTZ      NOT NULL DEFAULT now()
);
