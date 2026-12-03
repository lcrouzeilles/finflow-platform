package com.finflow.transaction_service.ledger;

/** Ledger accounts for money outside the customers (see V21__create_ledger.sql). */
public enum SystemAccount {
    /** Card money collected by Stripe for deposits. */
    STRIPE_CLEARING,
    /** Money owed out for withdrawals. */
    WITHDRAWALS_PAYABLE,
    /** Money in flight to other banks (external transfers). */
    EXTERNAL_BANK_CLEARING,
    /** Corrections made by an operator (AdjustmentService). */
    MANUAL_ADJUSTMENTS
}
