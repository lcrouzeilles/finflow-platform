package com.finflow.transaction_service.service;

import com.finflow.transaction_service.domain.transaction.Transaction;

/**
 * Tells the rest of the system that a transfer happened. Called inside the
 * transfer's database transaction, after the ledger entry is saved.
 *
 * <p>Production writes the event to the outbox in that same transaction
 * ({@link OutboxTransferEventEmitter}): the transfer and its event commit
 * together or not at all, and the relay publishes to Kafka afterwards,
 * retrying until it succeeds.
 */
public interface TransferEventEmitter {

    void emit(Transaction transfer);
}
