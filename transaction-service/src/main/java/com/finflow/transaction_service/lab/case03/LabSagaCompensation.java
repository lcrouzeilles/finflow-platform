package com.finflow.transaction_service.lab.case03;

import com.finflow.transaction_service.lab.LabBreakpoints;
import com.finflow.transaction_service.payout.ExternalTransfer;
import com.finflow.transaction_service.payout.RefundCompensation;
import com.finflow.transaction_service.payout.SagaCompensation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;

/**
 * The saga compensation with case 3's breakpoints. Every refund is also
 * recorded in {@code lab.refund_log}, in the same transaction as the
 * refund itself, so the double_refunds invariant sees exactly what moved.
 */
class LabSagaCompensation implements SagaCompensation {

    private static final Logger log = LoggerFactory.getLogger(LabSagaCompensation.class);

    private final LabBreakpoints breakpoints;
    private final RefundCompensation production;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate separateTransaction;

    LabSagaCompensation(
            LabBreakpoints breakpoints,
            RefundCompensation production,
            JdbcTemplate jdbc,
            PlatformTransactionManager transactionManager
    ) {
        this.breakpoints = breakpoints;
        this.production = production;
        this.jdbc = jdbc;
        this.separateTransaction = new TransactionTemplate(transactionManager);
        this.separateTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @Override
    public void compensate(ExternalTransfer transfer) {
        if (breakpoints.isOn(Case03Lab.NO_COMPENSATION)) {
            // BROKEN: the saga gives up; the debit is never undone.
            log.warn("LAB: external transfer {} failed without compensation (saga.no-compensation)", transfer.getId());
            transfer.refunded(BigDecimal.ZERO);
            return;
        }
        if (breakpoints.isOn(Case03Lab.NOT_IDEMPOTENT)) {
            // BROKEN: the refund commits on its own; a crash before the state
            // change leaves the saga COMPENSATING with the money already back.
            separateTransaction.executeWithoutResult(status -> {
                production.refund(transfer);
                record(transfer);
            });
        } else {
            production.refund(transfer);
            record(transfer);
        }
        if (breakpoints.isOn(Case03Lab.CRASH_AFTER_REFUND) && transfer.getAttempts() == 0) {
            throw new IllegalStateException("LAB: simulated crash after the refund of " + transfer.getId());
        }
        transfer.refunded(transfer.getAmount());
    }

    private void record(ExternalTransfer transfer) {
        jdbc.update("INSERT INTO lab.refund_log (external_transfer_id, amount) VALUES (?, ?)",
                transfer.getId(), transfer.getAmount());
    }
}
