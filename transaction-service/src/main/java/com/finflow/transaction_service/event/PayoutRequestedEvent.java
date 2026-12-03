package com.finflow.transaction_service.event;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Command from the saga orchestrator to the payout service: pay this
 * amount to the beneficiary at the external bank. {@code eventId} lets the
 * consumer ignore redeliveries; {@code externalTransferId} is the payout's
 * idempotency key at the bank.
 */
public record PayoutRequestedEvent(
        UUID eventId,
        UUID externalTransferId,
        BigDecimal amount,
        String currency,
        String beneficiaryBank,
        String beneficiaryAccount
) {
}
