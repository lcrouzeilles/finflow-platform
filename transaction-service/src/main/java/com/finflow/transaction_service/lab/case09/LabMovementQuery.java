package com.finflow.transaction_service.lab.case09;

import com.finflow.transaction_service.lab.LabBreakpoints;
import com.finflow.transaction_service.ledger.movements.KeysetMovementQuery;
import com.finflow.transaction_service.ledger.movements.MovementPage;
import com.finflow.transaction_service.ledger.movements.MovementQuery;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedDeque;

/**
 * The movements query with case 9's breakpoints. Every page is timed, so
 * the slow_movement_pages invariant counts the slow ones whatever the mode.
 */
class LabMovementQuery implements MovementQuery {

    static final long SLOW_MILLIS = 500;
    private static final String OFFSET_CURSOR = "offset:";

    private final KeysetMovementQuery production;
    private final LabBreakpoints breakpoints;
    private final JdbcTemplate jdbc;
    private final ConcurrentLinkedDeque<Instant> slowPages = new ConcurrentLinkedDeque<>();

    LabMovementQuery(KeysetMovementQuery production, LabBreakpoints breakpoints, JdbcTemplate jdbc) {
        this.production = production;
        this.breakpoints = breakpoints;
        this.jdbc = jdbc;
    }

    @Override
    public MovementPage page(UUID accountId, int limit, String cursor) {
        long start = System.nanoTime();
        try {
            if ("offset".equals(breakpoints.value(Case09Lab.PAGINATION)) || breakpoints.isOn(Case09Lab.N_PLUS_1)) {
                return broken(accountId, limit, cursor);
            }
            if (cursor != null && cursor.startsWith(OFFSET_CURSOR)) {
                cursor = null; // a cursor from offset mode: start over
            }
            return production.page(accountId, limit, cursor);
        } finally {
            if ((System.nanoTime() - start) / 1_000_000 > SLOW_MILLIS) {
                slowPages.add(Instant.now());
            }
        }
    }

    /** BROKEN variants: OFFSET pagination and/or one counterpart query per row. */
    private MovementPage broken(UUID accountId, int limit, String cursor) {
        boolean offsetMode = "offset".equals(breakpoints.value(Case09Lab.PAGINATION));
        boolean nPlusOne = breakpoints.isOn(Case09Lab.N_PLUS_1);
        if (!offsetMode) {
            // N+1 with keyset pages: the production query without its join, then a query per row.
            MovementPage page = production.page(accountId, limit,
                    cursor != null && cursor.startsWith(OFFSET_CURSOR) ? null : cursor);
            return new MovementPage(withCounterpartsOneByOne(page.items()), page.nextCursor());
        }
        int offset = cursor != null && cursor.startsWith(OFFSET_CURSOR)
                ? Integer.parseInt(cursor.substring(OFFSET_CURSOR.length())) : 0;
        String columns = nPlusOne
                ? "SELECT e.id, e.journal_id, e.direction, e.amount, e.currency, e.created_at, NULL AS counterpart"
                + " FROM journal_entries e "
                : KeysetMovementQuery.SELECT;
        List<MovementPage.Movement> rows = jdbc.query(columns + """
                 WHERE e.account_id = ?
                 ORDER BY e.created_at DESC, e.id DESC
                 LIMIT ? OFFSET ?
                """, (rs, n) -> new MovementPage.Movement(
                rs.getObject("journal_id", UUID.class), rs.getObject("id", UUID.class), rs.getString("direction"),
                rs.getBigDecimal("amount"), rs.getString("currency"), rs.getTimestamp("created_at").toInstant(),
                rs.getString("counterpart")), accountId, limit + 1, offset);
        boolean more = rows.size() > limit;
        List<MovementPage.Movement> items = more ? new ArrayList<>(rows.subList(0, limit)) : rows;
        if (nPlusOne) {
            items = withCounterpartsOneByOne(items);
        }
        return new MovementPage(items, more ? OFFSET_CURSOR + (offset + limit) : null);
    }

    private List<MovementPage.Movement> withCounterpartsOneByOne(List<MovementPage.Movement> items) {
        List<MovementPage.Movement> result = new ArrayList<>(items.size());
        for (MovementPage.Movement m : items) {
            String counterpart = jdbc.queryForObject("""
                    SELECT string_agg(coalesce(system_account, account_id::text), ', ')
                      FROM journal_entries WHERE journal_id = ? AND id <> ?
                    """, String.class, m.journalId(), m.entryId());
            result.add(new MovementPage.Movement(m.journalId(), m.entryId(), m.direction(), m.amount(), m.currency(),
                    m.createdAt(), counterpart));
        }
        return result;
    }

    double slowPagesInLastMinute() {
        Instant cutoff = Instant.now().minusSeconds(60);
        while (!slowPages.isEmpty() && slowPages.peekFirst().isBefore(cutoff)) {
            slowPages.pollFirst();
        }
        return slowPages.size();
    }
}
