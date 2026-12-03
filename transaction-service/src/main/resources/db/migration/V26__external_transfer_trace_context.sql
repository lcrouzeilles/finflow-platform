-- The trace and correlation id of the request that started each saga. The
-- orchestrator's later steps run on a schedule, outside that request; they
-- continue its trace and log with its correlation id, so the payout command,
-- the consumer, the bank call and a compensation all belong to the request
-- that asked for the transfer.
ALTER TABLE external_transfers
    ADD COLUMN trace_parent   VARCHAR(55),
    ADD COLUMN correlation_id VARCHAR(64);
