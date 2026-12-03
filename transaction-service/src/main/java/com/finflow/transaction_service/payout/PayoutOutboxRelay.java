package com.finflow.transaction_service.payout;

import com.finflow.transaction_service.config.CorrelationIdFilter;
import com.finflow.transaction_service.event.PayoutRequestedEvent;
import com.finflow.transaction_service.service.OutboxEventRelay;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

/**
 * Relays {@code PAYOUT_REQUESTED} outbox rows (the orchestrator's commands)
 * to {@value #TOPIC}, keyed by external transfer so the commands of one
 * saga stay in order.
 */
@Component
public class PayoutOutboxRelay implements OutboxEventRelay {

    public static final String TOPIC = "finflow.payout.requested";

    private static final long ACK_TIMEOUT_SECONDS = 10;

    private final KafkaTemplate<String, PayoutRequestedEvent> kafkaTemplate;
    private final ObjectMapper objectMapper;

    public PayoutOutboxRelay(KafkaTemplate<String, PayoutRequestedEvent> kafkaTemplate, ObjectMapper objectMapper) {
        this.kafkaTemplate = kafkaTemplate;
        this.objectMapper = objectMapper;
    }

    @Override
    public String eventType() {
        return SagaOrchestrator.PAYOUT_EVENT_TYPE;
    }

    @Override
    public void publishAndAwait(String payload, String correlationId) throws Exception {
        PayoutRequestedEvent command = objectMapper.readValue(payload, PayoutRequestedEvent.class);
        ProducerRecord<String, PayoutRequestedEvent> record =
                new ProducerRecord<>(TOPIC, command.externalTransferId().toString(), command);
        if (correlationId != null) {
            record.headers().add(CorrelationIdFilter.HEADER, correlationId.getBytes(StandardCharsets.UTF_8));
        }
        kafkaTemplate.send(record).get(ACK_TIMEOUT_SECONDS, TimeUnit.SECONDS);
    }
}
