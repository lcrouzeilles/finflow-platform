package com.finflow.transaction_service.payout;

/**
 * The external bank's answer to a payout: paid (with its reference) or
 * rejected (with its reason). A transport failure is not a result: the
 * client throws and the payout is retried with the same idempotency key.
 */
public record BankPayoutResult(boolean paid, String reference, String reason) {

    public static BankPayoutResult paid(String reference) {
        return new BankPayoutResult(true, reference, null);
    }

    public static BankPayoutResult rejected(String reason) {
        return new BankPayoutResult(false, null, reason);
    }
}
