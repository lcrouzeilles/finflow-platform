package com.finflow.transaction_service.payout;

/**
 * Undoes a saga's debit after the bank rejected its payout. There is no
 * rollback across services: the debit committed long ago, so the
 * compensation is a new operation, a refund.
 *
 * <p>Runs inside the orchestrator's transaction, with the saga row locked.
 */
public interface SagaCompensation {

    void compensate(ExternalTransfer transfer);
}
