package com.finflow.transaction_service.service;

import com.finflow.transaction_service.domain.outbox.OutboxEvent;
import com.finflow.transaction_service.domain.transaction.Transaction;
import com.finflow.transaction_service.event.TransferCompletedEvent;
import com.finflow.transaction_service.repository.OutboxEventRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

import java.util.UUID;

/**
 * Transactional outbox: the {@code TRANSFER_COMPLETED} event is a row in
 * {@code outbox_events}, written in the transfer's own transaction, so
 * there is no dual write between the database and Kafka. The in-process
 * event still fires for the after-commit cache eviction.
 */
@Component
public class OutboxTransferEventEmitter implements TransferEventEmitter {

    private final OutboxEventRepository outboxEventRepository;
    private final ObjectMapper objectMapper;
    private final ApplicationEventPublisher eventPublisher;

    public OutboxTransferEventEmitter(
            OutboxEventRepository outboxEventRepository,
            ObjectMapper objectMapper,
            ApplicationEventPublisher eventPublisher
    ) {
        this.outboxEventRepository = outboxEventRepository;
        this.objectMapper = objectMapper;
        this.eventPublisher = eventPublisher;
    }

    @Override
    public void emit(Transaction transfer) {
        TransferCompletedEvent event = event(transfer);

        outboxEventRepository.save(new OutboxEvent(
                event.eventId(),
                "TRANSACTION",
                transfer.getId(),
                TransferOutboxRelay.EVENT_TYPE,
                serialize(event)
        ));

        eventPublisher.publishEvent(event);
    }

    /**
     * The event for a transfer. Its id travels inside the payload so
     * consumers can deduplicate at-least-once deliveries; the transaction
     * id correlates it with the ledger.
     */
    public static TransferCompletedEvent event(Transaction transfer) {
        return new TransferCompletedEvent(
                UUID.randomUUID(),
                transfer.getId(),
                transfer.getSourceAccountId(),
                transfer.getDestinationAccountId()
        );
    }

    private String serialize(TransferCompletedEvent event) {
        try {
            return objectMapper.writeValueAsString(event);
        } catch (JacksonException exception) {
            throw new IllegalStateException("Failed to serialize transfer completed event", exception);
        }
    }
}
