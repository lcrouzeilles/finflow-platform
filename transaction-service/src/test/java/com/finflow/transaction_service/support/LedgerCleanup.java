package com.finflow.transaction_service.support;

import org.springframework.jdbc.core.JdbcTemplate;

/**
 * For tests that wipe the accounts table: the tables that reference
 * accounts (ledger, external transfers) go first.
 */
public final class LedgerCleanup {

    private LedgerCleanup() {
    }

    public static void deleteAccountDependents(JdbcTemplate jdbc) {
        jdbc.update("DELETE FROM journal_entries");
        jdbc.update("DELETE FROM ledger_adjustments");
        jdbc.update("DELETE FROM ledger_discrepancies");
        jdbc.update("DELETE FROM external_transfers");
    }
}
