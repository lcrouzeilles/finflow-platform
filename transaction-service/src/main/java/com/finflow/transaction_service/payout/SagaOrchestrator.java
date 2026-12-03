package com.finflow.transaction_service.payout;

import com.finflow.transaction_service.domain.outbox.OutboxEvent;
import com.finflow.transaction_service.event.PayoutRequestedEvent;
import com.finflow.transaction_service.repository.OutboxEventRepository;
import io.micrometer.core.instrument.Gauge;
import com.finflow.transaction_service.config.CorrelationIdFilter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import io.micrometer.observation.transport.ReceiverContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

/**
 * Runs the steps of external-transfer sagas. The saga's state is in the
 * database, so any instance can resume any saga after a crash; each step
 * runs in one transaction with the saga row locked (FOR UPDATE SKIP LOCKED),
 * so instances never run the same step twice.
 *
 * <ul>
 *   <li>DEBITED: send the payout command, through the outbox in the same
 *       transaction, and move to PAYOUT_REQUESTED.</li>
 *   <li>PAYOUT_REQUESTED past its timeout: send the command again (the bank
 *       deduplicates by saga id). A command lost to the dead letter topic or
 *       a payout service that was down does not leave the money stuck.</li>
 *   <li>COMPENSATING: refund the debit and move to FAILED.</li>
 * </ul>
 * A step that throws is retried later with exponential backoff.
 *
 * <p>Exports {@code finflow_saga_instances{state}}.
 */
@Component
public class SagaOrchestrator {

    public static final String PAYOUT_EVENT_TYPE = "PAYOUT_REQUESTED";
    static final int MAX_STEPS_PER_RUN = 50;

    private static final Logger log = LoggerFactory.getLogger(SagaOrchestrator.class);

    private final ExternalTransferRepository transfers;
    private final OutboxEventRepository outboxEventRepository;
    private final SagaCompensation compensation;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate transactionTemplate;
    private final JdbcTemplate jdbc;
    private final Duration payoutTimeout;
    private final ObservationRegistry observationRegistry;

    public SagaOrchestrator(
            ExternalTransferRepository transfers,
            OutboxEventRepository outboxEventRepository,
            SagaCompensation compensation,
            ObjectMapper objectMapper,
            PlatformTransactionManager transactionManager,
            JdbcTemplate jdbc,
            MeterRegistry meterRegistry,
            @Value("${finflow.saga.payout-timeout:2m}") Duration payoutTimeout,
            ObservationRegistry observationRegistry
    ) {
        this.transfers = transfers;
        this.outboxEventRepository = outboxEventRepository;
        this.compensation = compensation;
        this.objectMapper = objectMapper;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.jdbc = jdbc;
        this.payoutTimeout = payoutTimeout;
        this.observationRegistry = observationRegistry;

        Gauge.builder("finflow.saga.oldest.pending.age", this, SagaOrchestrator::oldestPendingAgeSeconds)
                .description("Seconds since the oldest unfinished saga last moved (0 when none)")
                .baseUnit("seconds")
                .register(meterRegistry);
        for (ExternalTransfer.State state : ExternalTransfer.State.values()) {
            Gauge.builder("finflow.saga.instances", this, self -> self.count(state))
                    .description("External-transfer sagas by state")
                    .tag("state", state.name())
                    .register(meterRegistry);
        }
    }

    @Scheduled(
            initialDelayString = "${finflow.saga.poll-interval-ms:1000}",
            fixedDelayString = "${finflow.saga.poll-interval-ms:1000}"
    )
    public void runDueSteps() {
        for (int i = 0; i < MAX_STEPS_PER_RUN; i++) {
            if (!runOneStep()) {
                return;
            }
        }
    }

    /** Runs the next due step, if any; returns whether there was one. */
    public boolean runOneStep() {
        UUID[] claimed = new UUID[1];
        try {
            Boolean ran = transactionTemplate.execute(status -> {
                List<ExternalTransfer> due = transfers.claimDue(1);
                if (due.isEmpty()) {
                    return false;
                }
                ExternalTransfer transfer = due.getFirst();
                claimed[0] = transfer.getId();
                inSagaContext(transfer, () -> step(transfer));
                return true;
            });
            return Boolean.TRUE.equals(ran);
        } catch (RuntimeException e) {
            if (claimed[0] == null) {
                throw e;
            }
            UUID id = claimed[0];
            log.warn("Saga step for external transfer {} failed, retrying later: {}", id, e.getMessage());
            transactionTemplate.executeWithoutResult(status ->
                    transfers.findByIdForUpdate(id).ifPresent(t -> t.retryLater(e.getMessage())));
            return true;
        }
    }

    /**
     * Runs a step as a child of the request that started the saga (its
     * stored traceparent is read like an incoming header) and with its
     * correlation id in the MDC. The outbox command written inside captures
     * both, so the Kafka send, the payout consumer and the bank call join the
     * same trace and logs.
     */
    private void inSagaContext(ExternalTransfer transfer, Runnable step) {
        ReceiverContext<ExternalTransfer> context = new ReceiverContext<>(
                (carrier, key) -> "traceparent".equals(key) ? carrier.getTraceParent() : null);
        context.setCarrier(transfer);
        if (transfer.getCorrelationId() != null) {
            MDC.put(CorrelationIdFilter.MDC_KEY, transfer.getCorrelationId());
        }
        try {
            Observation.createNotStarted("finflow.saga.step", () -> context, observationRegistry)
                    .contextualName("saga step " + transfer.getState())
                    .lowCardinalityKeyValue("saga.state", transfer.getState().name())
                    .observe(step);
        } finally {
            MDC.remove(CorrelationIdFilter.MDC_KEY);
        }
    }

    private void step(ExternalTransfer transfer) {
        switch (transfer.getState()) {
            case DEBITED -> requestPayout(transfer);
            case PAYOUT_REQUESTED -> resendPayout(transfer);
            case COMPENSATING -> compensation.compensate(transfer);
            default -> log.warn("External transfer {} claimed in state {}", transfer.getId(), transfer.getState());
        }
    }

    private void requestPayout(ExternalTransfer transfer) {
        sendPayoutCommand(transfer);
        transfer.payoutRequested(payoutTimeout);
    }

    private void resendPayout(ExternalTransfer transfer) {
        log.warn("External transfer {} got no payout answer within {}; sending the command again",
                transfer.getId(), payoutTimeout);
        sendPayoutCommand(transfer);
        transfer.payoutRequestResent(payoutTimeout);
    }

    private void sendPayoutCommand(ExternalTransfer transfer) {
        PayoutRequestedEvent command = new PayoutRequestedEvent(UUID.randomUUID(), transfer.getId(),
                transfer.getAmount(), transfer.getCurrency(), transfer.getBeneficiaryBank(),
                transfer.getBeneficiaryAccount());
        outboxEventRepository.save(new OutboxEvent(command.eventId(), "EXTERNAL_TRANSFER", transfer.getId(),
                PAYOUT_EVENT_TYPE, objectMapper.writeValueAsString(command)));
    }

    private double oldestPendingAgeSeconds() {
        Double age = jdbc.queryForObject("""
                SELECT coalesce(extract(epoch FROM now() - min(updated_at)), 0) FROM external_transfers
                 WHERE state IN ('DEBITED', 'PAYOUT_REQUESTED', 'COMPENSATING')
                """, Double.class);
        return age == null ? 0 : age;
    }

    private double count(ExternalTransfer.State state) {
        Long count = jdbc.queryForObject("SELECT count(*) FROM external_transfers WHERE state = ?",
                Long.class, state.name());
        return count == null ? 0 : count;
    }
}
