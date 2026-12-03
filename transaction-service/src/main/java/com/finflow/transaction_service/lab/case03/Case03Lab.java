package com.finflow.transaction_service.lab.case03;

import com.finflow.transaction_service.lab.LabBreakpoint;
import com.finflow.transaction_service.lab.LabBreakpoints;
import com.finflow.transaction_service.lab.LabInvariant;
import com.finflow.transaction_service.lab.LabOnly;
import com.finflow.transaction_service.lab.LabPreset;
import com.finflow.transaction_service.payout.RefundCompensation;
import com.finflow.transaction_service.payout.SagaCompensation;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

import java.util.Map;

/**
 * Case 3 (sagas): a transfer to another bank whose payout is rejected.
 *
 * <ul>
 *   <li>{@code saga.no-compensation}: the saga ends FAILED without
 *       refunding; the customer's money stays in clearing.</li>
 *   <li>{@code saga.compensation-not-idempotent}: the refund commits in its
 *       own transaction, separate from the saga's state change.</li>
 *   <li>{@code saga.crash-after-refund}: the first compensation attempt of
 *       each saga crashes right after refunding. Atomic (production), the
 *       refund rolls back with it and the retry refunds once; with the
 *       previous breakpoint on, the refund survives and the retry refunds
 *       again.</li>
 * </ul>
 */
@LabOnly
@Configuration
public class Case03Lab {

    static final String NO_COMPENSATION = "saga.no-compensation";
    static final String NOT_IDEMPOTENT = "saga.compensation-not-idempotent";
    static final String CRASH_AFTER_REFUND = "saga.crash-after-refund";

    @Bean
    LabBreakpoint noCompensation() {
        return LabBreakpoint.toggle(NO_COMPENSATION, 3,
                "Si el banco rechaza el pago, la saga termina FAILED sin devolver el débito.");
    }

    @Bean
    LabBreakpoint compensationNotIdempotent() {
        return LabBreakpoint.toggle(NOT_IDEMPOTENT, 3,
                "El reembolso se confirma en su propia transacción, separado del cambio de estado de la saga.");
    }

    @Bean
    LabBreakpoint crashAfterRefund() {
        return LabBreakpoint.toggle(CRASH_AFTER_REFUND, 3,
                "El primer intento de compensación de cada saga falla justo después de reembolsar y se reintenta.");
    }

    @Bean
    LabPreset case3NoCompensation() {
        return new LabPreset("case-3-no-compensation", "Sagas sin compensación: el débito nunca vuelve",
                Map.of(NO_COMPENSATION, "on"));
    }

    @Bean
    LabPreset case3DoubleRefund() {
        return new LabPreset("case-3-double-refund", "Compensación no atómica que se reintenta: reembolso doble",
                Map.of(NOT_IDEMPOTENT, "on", CRASH_AFTER_REFUND, "on"));
    }

    @Bean
    LabPreset case3CrashButAtomic() {
        return new LabPreset("case-3-crash-but-atomic",
                "La compensación falla y se reintenta, pero es atómica: un solo reembolso",
                Map.of(CRASH_AFTER_REFUND, "on"));
    }

    @Bean
    LabInvariant stuckDebits() {
        return LabInvariant.sql("stuck_debits", 3, "Sagas con el dinero debitado y sin resultado hace más de 2 minutos", """
                SELECT count(*) FROM external_transfers
                 WHERE state IN ('DEBITED', 'PAYOUT_REQUESTED', 'COMPENSATING')
                   AND updated_at < now() - interval '2 minutes'
                """);
    }

    @Bean
    LabInvariant unrefundedFailures() {
        return LabInvariant.sql("unrefunded_failures", 3, "Sagas fallidas cuyo débito no se devolvió",
                "SELECT count(*) FROM external_transfers WHERE state = 'FAILED' AND refunded_amount < amount");
    }

    @Bean
    LabInvariant doubleRefunds() {
        return LabInvariant.sql("double_refunds", 3, "Sagas reembolsadas más de una vez", """
                SELECT count(*) FROM (
                    SELECT external_transfer_id FROM lab.refund_log
                     GROUP BY external_transfer_id HAVING count(*) > 1
                ) r
                """);
    }

    @Bean
    @Primary
    SagaCompensation labSagaCompensation(
            LabBreakpoints breakpoints,
            RefundCompensation production,
            JdbcTemplate jdbc,
            PlatformTransactionManager transactionManager
    ) {
        return new LabSagaCompensation(breakpoints, production, jdbc, transactionManager);
    }
}
