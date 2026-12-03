package com.finflow.transaction_service.payout.bank;

import com.finflow.transaction_service.event.PayoutRequestedEvent;
import com.finflow.transaction_service.payout.BankPayoutResult;

/**
 * The external bank's payout API. Each payout carries the external
 * transfer id as its Idempotency-Key, so asking again after a timeout
 * cannot pay twice.
 */
public interface ExternalBankClient {

    /**
     * @return the bank's decision
     * @throws BankUnavailableException when there is no decision (timeout,
     *         connection failure, 5xx): the payout must be retried
     */
    default BankPayoutResult requestPayout(PayoutRequestedEvent payout) {
        return requestPayout(payout, payout.externalTransferId().toString());
    }

    /** The same, with an explicit Idempotency-Key for the bank. */
    BankPayoutResult requestPayout(PayoutRequestedEvent payout, String idempotencyKey);
}
