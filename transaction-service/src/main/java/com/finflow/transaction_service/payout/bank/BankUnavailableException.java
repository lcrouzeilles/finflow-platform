package com.finflow.transaction_service.payout.bank;

/** The bank gave no decision for a payout; retry it with the same idempotency key. */
public class BankUnavailableException extends RuntimeException {

    public BankUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
