package com.finflow.transaction_service.ledger.movements;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

/**
 * Production pagination: keyset (a.k.a. seek). The cursor is the
 * (created_at, id) of the last row returned, and the next page reads rows
 * strictly older than it, straight from the composite index
 * idx_journal_entries_account_created. Page 5,000 costs what page 1 costs;
 * the price is that clients cannot jump to an arbitrary page.
 *
 * <p>The counterpart of each entry comes in the same statement (a lateral
 * join), never one extra query per row.
 */
@Component
public class KeysetMovementQuery implements MovementQuery {

    static final RowMapper<MovementPage.Movement> ROW = (rs, n) -> new MovementPage.Movement(
            rs.getObject("journal_id", UUID.class),
            rs.getObject("id", UUID.class),
            rs.getString("direction"),
            rs.getBigDecimal("amount"),
            rs.getString("currency"),
            rs.getTimestamp("created_at").toInstant(),
            rs.getString("counterpart"));

    /** Columns plus the counterpart, shared by the lab's variants. */
    public static final String SELECT = """
            SELECT e.id, e.journal_id, e.direction, e.amount, e.currency, e.created_at,
                   c.counterpart
              FROM journal_entries e
              LEFT JOIN LATERAL (
                   SELECT string_agg(coalesce(o.system_account, o.account_id::text), ', ') AS counterpart
                     FROM journal_entries o
                    WHERE o.journal_id = e.journal_id AND o.id <> e.id
              ) c ON true
            """;

    private final JdbcTemplate jdbc;

    public KeysetMovementQuery(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public MovementPage page(UUID accountId, int limit, String cursor) {
        List<MovementPage.Movement> rows;
        if (cursor == null) {
            rows = jdbc.query(SELECT + """
                     WHERE e.account_id = ?
                     ORDER BY e.created_at DESC, e.id DESC
                     LIMIT ?
                    """, ROW, accountId, limit + 1);
        } else {
            Cursor after = Cursor.decode(cursor);
            rows = jdbc.query(SELECT + """
                     WHERE e.account_id = ? AND (e.created_at, e.id) < (?, ?)
                     ORDER BY e.created_at DESC, e.id DESC
                     LIMIT ?
                    """, ROW, accountId, Timestamp.from(after.createdAt()), after.id(), limit + 1);
        }
        return page(rows, limit);
    }

    /** Fetches one row more than asked: its presence means there is a next page. */
    static MovementPage page(List<MovementPage.Movement> rows, int limit) {
        if (rows.size() <= limit) {
            return new MovementPage(rows, null);
        }
        List<MovementPage.Movement> items = new ArrayList<>(rows.subList(0, limit));
        MovementPage.Movement last = items.getLast();
        return new MovementPage(items, new Cursor(last.createdAt(), last.entryId()).encode());
    }

    /** (created_at, id) of the last row of a page, as an opaque string. */
    public record Cursor(Instant createdAt, UUID id) {

        public String encode() {
            return Base64.getUrlEncoder().withoutPadding()
                    .encodeToString((createdAt.toString() + "|" + id).getBytes(StandardCharsets.UTF_8));
        }

        public static Cursor decode(String cursor) {
            try {
                String[] parts = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8).split("\\|");
                return new Cursor(Instant.parse(parts[0]), UUID.fromString(parts[1]));
            } catch (RuntimeException e) {
                throw new IllegalArgumentException("Invalid cursor");
            }
        }
    }
}
