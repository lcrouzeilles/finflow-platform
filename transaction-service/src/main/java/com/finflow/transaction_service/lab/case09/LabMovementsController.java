package com.finflow.transaction_service.lab.case09;

import com.finflow.transaction_service.lab.LabBreakpoints;
import com.finflow.transaction_service.lab.LabOnly;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.UUID;

/**
 * Case 9 support: history to page through, and the index that the
 * {@code movements.index-dropped} breakpoint removes.
 */
@LabOnly
@RestController
@RequestMapping("/lab/movements")
public class LabMovementsController {

    static final String INDEX = "idx_journal_entries_account_created";

    private static final Logger log = LoggerFactory.getLogger(LabMovementsController.class);

    private final JdbcTemplate jdbc;
    private final LabBreakpoints breakpoints;

    public LabMovementsController(JdbcTemplate jdbc, LabBreakpoints breakpoints) {
        this.jdbc = jdbc;
        this.breakpoints = breakpoints;
    }

    /**
     * Adds {@code entries} past movements to an account (an even number):
     * $1 credits and debits against MANUAL_ADJUSTMENTS, one second apart and
     * older than anything real, so the balance and the ledger keep agreeing.
     */
    @PostMapping("/seed")
    public Map<String, Object> seed(@RequestBody SeedRequest request) {
        int journals = Math.max(1, Math.min(500_000, request.entries())) / 2 * 2;
        String currency = jdbc.queryForObject("SELECT currency FROM accounts WHERE id = ?", String.class,
                request.accountId());
        long start = System.currentTimeMillis();
        int inserted = jdbc.update("""
                WITH j AS (
                    SELECT gen_random_uuid() AS journal_id, i,
                           now() - interval '30 days' - (i * interval '1 second') AS at
                      FROM generate_series(1, ?) i
                )
                INSERT INTO journal_entries (id, journal_id, account_id, system_account, direction, amount, currency, created_at)
                SELECT gen_random_uuid(), journal_id, ?, NULL,
                       CASE WHEN i % 2 = 0 THEN 'CREDIT' ELSE 'DEBIT' END, 1.00, ?, at FROM j
                UNION ALL
                SELECT gen_random_uuid(), journal_id, NULL, 'MANUAL_ADJUSTMENTS',
                       CASE WHEN i % 2 = 0 THEN 'DEBIT' ELSE 'CREDIT' END, 1.00, ?, at FROM j
                """, journals, request.accountId(), currency, currency);
        jdbc.execute("ANALYZE journal_entries");
        log.warn("LAB: seeded {} movements on account {} in {} ms", journals, request.accountId(),
                System.currentTimeMillis() - start);
        return Map.of("accountId", request.accountId(), "movements", journals, "rows", inserted);
    }

    /** Keeps the index in line with the breakpoint (CONCURRENTLY: no table lock). */
    @Scheduled(fixedDelay = 2000)
    public void syncIndex() {
        boolean exists = Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM pg_indexes WHERE indexname = ?)", Boolean.class, INDEX));
        boolean wantDropped = breakpoints.isOn(Case09Lab.INDEX_DROPPED);
        if (wantDropped && exists) {
            log.warn("LAB: dropping index {} (movements.index-dropped)", INDEX);
            jdbc.execute("DROP INDEX CONCURRENTLY IF EXISTS " + INDEX);
        } else if (!wantDropped && !exists) {
            log.warn("LAB: creating index {} again", INDEX);
            jdbc.execute("CREATE INDEX CONCURRENTLY IF NOT EXISTS " + INDEX
                    + " ON journal_entries (account_id, created_at DESC, id DESC) WHERE account_id IS NOT NULL");
        }
    }

    public record SeedRequest(UUID accountId, int entries) {
    }
}
