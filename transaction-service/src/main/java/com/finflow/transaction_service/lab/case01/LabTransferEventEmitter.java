package com.finflow.transaction_service.lab.case01;

import com.finflow.transaction_service.config.CorrelationIdFilter;
import com.finflow.transaction_service.domain.transaction.Transaction;
import com.finflow.transaction_service.event.TransferCompletedEvent;
import com.finflow.transaction_service.event.TransferEventProducer;
import com.finflow.transaction_service.lab.LabBreakpoints;
import com.finflow.transaction_service.service.OutboxTransferEventEmitter;
import com.finflow.transaction_service.service.TransferEventEmitter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.concurrent.ThreadLocalRandom;

/**
 * Production outbox, or the BROKEN dual write when {@code outbox.bypass}
 * is on. Either way {@code crash.next-commit} kills the process right after
 * the commit.
 */
class LabTransferEventEmitter implements TransferEventEmitter {

    private static final Logger log = LoggerFactory.getLogger(LabTransferEventEmitter.class);

    private final LabBreakpoints breakpoints;
    private final OutboxTransferEventEmitter production;
    private final TransferEventProducer producer;
    private final ApplicationEventPublisher eventPublisher;
    private final LabCrash crash;

    LabTransferEventEmitter(
            LabBreakpoints breakpoints,
            OutboxTransferEventEmitter production,
            TransferEventProducer producer,
            ApplicationEventPublisher eventPublisher,
            LabCrash crash
    ) {
        this.breakpoints = breakpoints;
        this.production = production;
        this.producer = producer;
        this.eventPublisher = eventPublisher;
        this.crash = crash;
    }

    @Override
    public void emit(Transaction transfer) {
        if (!breakpoints.isOn(Case01Lab.OUTBOX_BYPASS)) {
            production.emit(transfer);
            afterCommit(() -> crash.maybeCrash("after the transfer committed (outbox row saved)"));
            return;
        }

        // BROKEN: dual write. The cache eviction still needs the in-process
        // event; the Kafka send happens after the commit, unprotected.
        TransferCompletedEvent event = OutboxTransferEventEmitter.event(transfer);
        eventPublisher.publishEvent(event);
        String correlationId = MDC.get(CorrelationIdFilter.MDC_KEY);
        afterCommit(() -> publishDirectly(event, correlationId));
    }

    private void publishDirectly(TransferCompletedEvent event, String correlationId) {
        crash.maybeCrash("between the COMMIT and the publish (dual write)");
        if (ThreadLocalRandom.current().nextInt(100) < breakpoints.intValue(Case01Lab.CRASH_PCT)) {
            log.warn("LAB: simulated crash between COMMIT and publish; event {} of transaction {} is lost",
                    event.eventId(), event.transactionId());
            return;
        }
        try {
            producer.publishAndAwait(event, correlationId);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.error("LAB dual write: publish interrupted; event {} is lost", event.eventId());
        } catch (Exception e) {
            // Nothing will retry it: the transfer is committed, the event is gone.
            log.error("LAB dual write: publish failed; event {} of transaction {} is lost: {}",
                    event.eventId(), event.transactionId(), e.getMessage());
        }
    }

    private static void afterCommit(Runnable action) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                action.run();
            }
        });
    }
}
