package com.finflow.transaction_service.lab.case01;

import com.finflow.transaction_service.event.TransferEventProducer;
import com.finflow.transaction_service.lab.LabBreakpoint;
import com.finflow.transaction_service.lab.LabBreakpoints;
import com.finflow.transaction_service.lab.LabInvariant;
import com.finflow.transaction_service.lab.LabOnly;
import com.finflow.transaction_service.lab.LabPreset;
import com.finflow.transaction_service.service.OutboxPublishGate;
import com.finflow.transaction_service.service.OutboxTransferEventEmitter;
import com.finflow.transaction_service.service.TransferEventEmitter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

import java.util.Map;

/**
 * Case 1 (lost messages): the transfer is saved but the event that tells
 * everyone else never leaves.
 *
 * <ul>
 *   <li>{@code outbox.bypass}: the dual write. The transfer commits, then
 *       the event is sent straight to Kafka; nothing ties the two together.</li>
 *   <li>{@code dualwrite.crash-pct}: how often the process "dies" between
 *       that commit and that send (the event is skipped, as a crash would).</li>
 *   <li>{@code crash.next-commit}: really kills the JVM right after the next
 *       transfer commits, once. With the outbox the event survives in the
 *       table and is published after the restart; with the dual write it is
 *       gone.</li>
 *   <li>{@code relay.paused}: the outbox relay stops. Transfers keep
 *       working, events wait; delayed, not lost.</li>
 * </ul>
 */
@LabOnly
@Configuration
public class Case01Lab {

    static final String OUTBOX_BYPASS = "outbox.bypass";
    static final String CRASH_PCT = "dualwrite.crash-pct";
    static final String CRASH_NEXT_COMMIT = "crash.next-commit";
    static final String RELAY_PAUSED = "relay.paused";

    @Bean
    LabBreakpoint outboxBypass() {
        return LabBreakpoint.toggle(OUTBOX_BYPASS, 1,
                "Dual write: la transferencia se guarda y después se publica el evento directo a Kafka, sin outbox.");
    }

    @Bean
    LabBreakpoint dualWriteCrashPct() {
        return LabBreakpoint.slider(CRASH_PCT, 1,
                "Con dual write: porcentaje de transferencias en que el proceso \"se cae\" entre el COMMIT y el publish.",
                0, 100);
    }

    @Bean
    LabBreakpoint crashNextCommit() {
        return LabBreakpoint.toggle(CRASH_NEXT_COMMIT, 1,
                "Mata el proceso (de verdad) apenas se confirme la próxima transferencia. Se apaga solo; el "
                        + "contenedor o el pod se reinicia.");
    }

    @Bean
    LabBreakpoint relayPaused() {
        return LabBreakpoint.toggle(RELAY_PAUSED, 1,
                "Detiene el relay del outbox: las transferencias siguen, los eventos esperan en la tabla.");
    }

    @Bean
    LabPreset case1DualWrite() {
        return new LabPreset("case-1-dual-write", "Dual write con caídas entre el commit y el publish",
                Map.of(OUTBOX_BYPASS, "on", CRASH_PCT, "30"));
    }

    @Bean
    LabPreset case1RelayPaused() {
        return new LabPreset("case-1-relay-paused", "Outbox con el relay detenido: eventos demorados, no perdidos",
                Map.of(RELAY_PAUSED, "on"));
    }

    /**
     * Transfers older than the grace period whose event never reached
     * Kafka and is not waiting in the outbox either.
     */
    @Bean
    LabInvariant lostEvents(@Value("${finflow.lab.lost-event-grace-seconds:30}") int graceSeconds) {
        return LabInvariant.sql("lost_events", 1, "Transferencias cuyo evento nunca llegó a Kafka", """
                SELECT count(*) FROM transactions t
                 WHERE t.type = 'TRANSFER' AND t.status = 'COMPLETED'
                   AND t.created_at > (SELECT started_at FROM lab.auditor_state)
                   AND t.created_at < now() - make_interval(secs => %d)
                   AND NOT EXISTS (SELECT 1 FROM lab.event_receipts r WHERE r.transaction_id = t.id)
                   AND NOT EXISTS (SELECT 1 FROM outbox_events o
                                    WHERE o.aggregate_id = t.id
                                      AND o.published_at IS NULL AND o.failed_at IS NULL)
                """.formatted(graceSeconds));
    }

    @Bean
    @Primary
    TransferEventEmitter labTransferEventEmitter(
            LabBreakpoints breakpoints,
            OutboxTransferEventEmitter production,
            TransferEventProducer producer,
            ApplicationEventPublisher eventPublisher,
            LabCrash crash
    ) {
        return new LabTransferEventEmitter(breakpoints, production, producer, eventPublisher, crash);
    }

    @Bean
    @Primary
    OutboxPublishGate labOutboxPublishGate(LabBreakpoints breakpoints) {
        return new OutboxPublishGate() {
            @Override
            public boolean isOpen() {
                return !breakpoints.isOn(RELAY_PAUSED);
            }
        };
    }
}
