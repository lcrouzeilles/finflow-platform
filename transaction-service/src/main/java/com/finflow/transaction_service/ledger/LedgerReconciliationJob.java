package com.finflow.transaction_service.ledger;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Compares every account's cached balance with its ledger balance (credits
 * minus debits) and keeps {@code ledger_discrepancies} up to date: a row
 * per account that disagrees, removed once they agree again. It reports,
 * never corrects; fixing a balance is a decision for a person, recorded as
 * a new journal.
 *
 * <p>Exports {@code finflow_ledger_discrepancies} (accounts that disagree)
 * and {@code finflow_ledger_unbalanced_journals} (journals whose debits and
 * credits differ, which {@link LedgerService} should make impossible).
 */
@Component
public class LedgerReconciliationJob {

    private static final Logger log = LoggerFactory.getLogger(LedgerReconciliationJob.class);

    static final String METRIC_DISCREPANCIES = "finflow.ledger.discrepancies";
    static final String METRIC_UNBALANCED = "finflow.ledger.unbalanced.journals";

    private final JdbcTemplate jdbc;
    private volatile long unbalancedJournals;

    public LedgerReconciliationJob(JdbcTemplate jdbc, MeterRegistry meterRegistry) {
        this.jdbc = jdbc;
        Gauge.builder(METRIC_DISCREPANCIES, this, LedgerReconciliationJob::openDiscrepancies)
                .description("Accounts whose cached balance disagrees with the ledger")
                .register(meterRegistry);
        Gauge.builder(METRIC_UNBALANCED, this, job -> job.unbalancedJournals)
                .description("Journals whose debits and credits differ")
                .register(meterRegistry);
    }

    @Scheduled(
            initialDelayString = "${finflow.ledger.reconciliation-interval-ms:300000}",
            fixedDelayString = "${finflow.ledger.reconciliation-interval-ms:300000}"
    )
    @Transactional
    public void reconcile() {
        int found = jdbc.update("""
                INSERT INTO ledger_discrepancies
                    (account_id, balance, ledger_balance, difference, first_detected_at, last_checked_at)
                SELECT a.id, a.balance, coalesce(l.total, 0), a.balance - coalesce(l.total, 0), now(), now()
                  FROM accounts a
                  LEFT JOIN (SELECT account_id,
                                    sum(CASE direction WHEN 'CREDIT' THEN amount ELSE -amount END) AS total
                               FROM journal_entries
                              WHERE account_id IS NOT NULL
                              GROUP BY account_id) l ON l.account_id = a.id
                 WHERE a.balance <> coalesce(l.total, 0)
                ON CONFLICT (account_id) DO UPDATE
                   SET balance = EXCLUDED.balance,
                       ledger_balance = EXCLUDED.ledger_balance,
                       difference = EXCLUDED.difference,
                       last_checked_at = now()
                """);
        int resolved = jdbc.update("""
                DELETE FROM ledger_discrepancies d
                 USING accounts a
                 WHERE a.id = d.account_id
                   AND a.balance = (SELECT coalesce(sum(CASE direction WHEN 'CREDIT' THEN amount ELSE -amount END), 0)
                                      FROM journal_entries WHERE account_id = a.id)
                """);
        Long unbalanced = jdbc.queryForObject("""
                SELECT count(*) FROM (
                    SELECT journal_id FROM journal_entries
                     GROUP BY journal_id
                    HAVING sum(CASE direction WHEN 'DEBIT' THEN amount ELSE -amount END) <> 0
                ) j
                """, Long.class);
        unbalancedJournals = unbalanced == null ? 0 : unbalanced;

        if (found > 0 || unbalancedJournals > 0) {
            log.warn("Ledger reconciliation: {} accounts disagree with the ledger, {} unbalanced journals",
                    found, unbalancedJournals);
        } else if (resolved > 0) {
            log.info("Ledger reconciliation: {} discrepancies resolved", resolved);
        }
    }

    long openDiscrepancies() {
        Long count = jdbc.queryForObject("SELECT count(*) FROM ledger_discrepancies", Long.class);
        return count == null ? 0 : count;
    }
}
