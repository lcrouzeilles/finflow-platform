package com.finflow.transaction_service.lab.case01;

import com.finflow.transaction_service.event.TransferCompletedEvent;
import com.finflow.transaction_service.lab.LabOnly;
import com.finflow.transaction_service.lab.LabSchema;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Listens to {@code finflow.transfer.completed} in its own consumer group,
 * like an independent downstream service, and records which transactions
 * it heard about. It is the ground truth for the {@code lost_events}
 * invariant: a transfer it never hears about was lost.
 */
@LabOnly
@Component
public class LabEventAuditor {

    static final String GROUP = "finflow-lab-auditor";

    private final JdbcTemplate jdbc;

    public LabEventAuditor(JdbcTemplate jdbc, LabSchema schema) {
        this.jdbc = jdbc;
        jdbc.update("INSERT INTO lab.auditor_state (id) VALUES (1) ON CONFLICT (id) DO NOTHING");
    }

    @KafkaListener(topics = "finflow.transfer.completed", groupId = GROUP)
    public void onTransferCompleted(TransferCompletedEvent event) {
        jdbc.update("""
                INSERT INTO lab.event_receipts (transaction_id, event_id) VALUES (?, ?)
                ON CONFLICT (transaction_id) DO NOTHING
                """, event.transactionId(), event.eventId());
    }
}
