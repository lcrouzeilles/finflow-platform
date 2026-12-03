package com.finflow.transaction_service.ledger;

import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Posts journals to {@code journal_entries}, inside the caller's database
 * transaction: the balance change, the ledger transaction and its journal
 * commit together. Entries are append-only; a correction is a new journal,
 * never an update.
 */
@Service
public class LedgerService {

    /** Span attribute with the journal id: the transaction or external transfer id. */
    public static final String SPAN_TAG = "finflow.journal.id";

    private final JdbcTemplate jdbc;
    private final ObjectProvider<Tracer> tracer;

    public LedgerService(JdbcTemplate jdbc, ObjectProvider<Tracer> tracer) {
        this.jdbc = jdbc;
        this.tracer = tracer;
    }

    /**
     * Writes the journal's entries.
     *
     * @throws IllegalStateException when the journal is unbalanced or
     *         malformed: a bug in the caller, never a client error
     */
    public void post(Journal journal) {
        List<String> problems = journal.problems();
        if (!problems.isEmpty()) {
            throw new IllegalStateException("Refusing to post journal " + journal.id() + ": " + problems);
        }
        tagCurrentSpan(journal);
        Timestamp now = Timestamp.from(Instant.now());
        jdbc.batchUpdate("""
                INSERT INTO journal_entries
                    (id, journal_id, account_id, system_account, direction, amount, currency, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """, journal.entries(), journal.entries().size(), (statement, entry) -> {
            statement.setObject(1, UUID.randomUUID());
            statement.setObject(2, journal.id());
            statement.setObject(3, entry.accountId());
            statement.setString(4, entry.systemAccount() == null ? null : entry.systemAccount().name());
            statement.setString(5, entry.direction().name());
            statement.setBigDecimal(6, entry.amount());
            statement.setString(7, journal.currency());
            statement.setTimestamp(8, now);
        });
    }

    /**
     * Makes the request's trace findable by the id of the money movement it
     * made (Tempo: {@code { span.finflow.journal.id = "<id>" }}).
     */
    private void tagCurrentSpan(Journal journal) {
        Tracer current = tracer.getIfAvailable();
        Span span = current == null ? null : current.currentSpan();
        if (span != null) {
            span.tag(SPAN_TAG, journal.id().toString());
        }
    }

    /** Credits minus debits of a customer account: what its balance must be. */
    public BigDecimal ledgerBalance(UUID accountId) {
        return jdbc.queryForObject("""
                SELECT coalesce(sum(CASE direction WHEN 'CREDIT' THEN amount ELSE -amount END), 0)
                  FROM journal_entries WHERE account_id = ?
                """, BigDecimal.class, accountId);
    }
}
