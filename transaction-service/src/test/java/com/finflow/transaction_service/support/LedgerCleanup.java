package com.finflow.transaction_service.support;

import org.springframework.jdbc.core.JdbcTemplate;

/**
 * For tests that wipe the accounts table: the ledger tables reference
 * accounts, so they go first.
 */
public final class LedgerCleanup {

    private LedgerCleanup() {
    }

    public static void deleteLedger(JdbcTemplate jdbc) {
        jdbc.update("DELETE FROM journal_entries");
        jdbc.update("DELETE FROM ledger_adjustments");
        jdbc.update("DELETE FROM ledger_discrepancies");
    }
}
