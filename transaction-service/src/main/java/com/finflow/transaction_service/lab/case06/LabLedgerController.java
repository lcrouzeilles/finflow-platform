package com.finflow.transaction_service.lab.case06;

import com.finflow.transaction_service.lab.LabOnly;
import com.finflow.transaction_service.ledger.LedgerReconciliationJob;
import com.finflow.transaction_service.ledger.LedgerService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Case 6 inspection for scenarios: an account's balance next to its
 * ledger, and running the (production) reconciliation now instead of
 * waiting for its schedule.
 */
@LabOnly
@RestController
@RequestMapping("/lab/ledger")
public class LabLedgerController {

    private final JdbcTemplate jdbc;
    private final LedgerService ledgerService;
    private final LedgerReconciliationJob reconciliation;

    public LabLedgerController(JdbcTemplate jdbc, LedgerService ledgerService, LedgerReconciliationJob reconciliation) {
        this.jdbc = jdbc;
        this.ledgerService = ledgerService;
        this.reconciliation = reconciliation;
    }

    @GetMapping("/accounts/{accountId}")
    public Map<String, Object> account(@PathVariable UUID accountId) {
        BigDecimal balance = jdbc.queryForObject("SELECT balance FROM accounts WHERE id = ?", BigDecimal.class, accountId);
        List<Map<String, Object>> entries = jdbc.queryForList("""
                SELECT journal_id, direction, amount, currency, created_at,
                       (SELECT string_agg(coalesce(o.system_account, o.account_id::text), ', ')
                          FROM journal_entries o
                         WHERE o.journal_id = e.journal_id AND o.id <> e.id) AS counterpart
                  FROM journal_entries e
                 WHERE account_id = ?
                 ORDER BY created_at, id
                """, accountId);
        return Map.of(
                "accountId", accountId,
                "balance", balance,
                "ledgerBalance", ledgerService.ledgerBalance(accountId),
                "entries", entries);
    }

    /** Runs the reconciliation now and returns the open discrepancies. */
    @PostMapping("/reconcile")
    public List<Map<String, Object>> reconcile() {
        reconciliation.reconcile();
        return jdbc.queryForList("SELECT * FROM ledger_discrepancies ORDER BY first_detected_at");
    }
}
