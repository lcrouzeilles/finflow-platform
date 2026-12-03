package com.finflow.transaction_service.lab.case02;

import com.finflow.transaction_service.event.PayoutRequestedEvent;
import com.finflow.transaction_service.lab.LabBreakpoints;
import com.finflow.transaction_service.payout.BankPayoutResult;
import com.finflow.transaction_service.payout.bank.ExternalBankClient;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.UUID;

/**
 * The production bank client, recording every payout the bank paid (with
 * the key it was paid under) in {@code lab.bank_payouts}. With
 * {@code consumer.no-dedup} on, BROKEN: a new key on every attempt, so a
 * redelivered command is a new payout for the bank too.
 */
class LabBankClient implements ExternalBankClient {

    private final ExternalBankClient production;
    private final LabBreakpoints breakpoints;
    private final JdbcTemplate jdbc;

    LabBankClient(ExternalBankClient production, LabBreakpoints breakpoints, JdbcTemplate jdbc) {
        this.production = production;
        this.breakpoints = breakpoints;
        this.jdbc = jdbc;
    }

    @Override
    public BankPayoutResult requestPayout(PayoutRequestedEvent payout, String idempotencyKey) {
        String key = breakpoints.isOn(Case02Lab.NO_DEDUP) ? "lab-" + UUID.randomUUID() : idempotencyKey;
        BankPayoutResult result = production.requestPayout(payout, key);
        if (result.paid()) {
            jdbc.update("INSERT INTO lab.bank_payouts (external_transfer_id, idempotency_key) VALUES (?, ?)",
                    payout.externalTransferId(), key);
        }
        return result;
    }
}
