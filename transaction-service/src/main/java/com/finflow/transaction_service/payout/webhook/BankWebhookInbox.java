package com.finflow.transaction_service.payout.webhook;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.sql.Timestamp;
import java.time.Instant;

/**
 * The {@code bank_webhook_inbox} table: one row per notification event id,
 * claimed inside the transaction that applies it.
 */
@Component
public class BankWebhookInbox {

    private final JdbcTemplate jdbc;

    public BankWebhookInbox(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** True the first time an event id is seen; false for a redelivery. */
    public boolean claim(BankWebhookService.BankWebhook webhook) {
        return jdbc.update("""
                INSERT INTO bank_webhook_inbox (event_id, event_type, payout_id, outcome, received_at)
                VALUES (?, ?, ?, 'RECEIVED', ?)
                ON CONFLICT (event_id) DO NOTHING
                """, webhook.eventId(), webhook.type(), webhook.payoutId(), Timestamp.from(Instant.now())) == 1;
    }

    public void record(BankWebhookService.BankWebhook webhook, BankWebhookService.Outcome outcome) {
        jdbc.update("UPDATE bank_webhook_inbox SET outcome = ? WHERE event_id = ?", outcome.name(), webhook.eventId());
    }
}
