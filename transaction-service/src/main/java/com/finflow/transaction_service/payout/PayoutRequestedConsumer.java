package com.finflow.transaction_service.payout;

import com.finflow.transaction_service.config.CorrelationIdFilter;
import com.finflow.transaction_service.event.PayoutRequestedEvent;
import org.slf4j.MDC;
import org.springframework.context.annotation.Profile;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;

/** Listens to the orchestrator's payout commands and hands them to {@link PayoutRequestHandler}. */
@Component
@Profile("!test")
public class PayoutRequestedConsumer {

    private final PayoutRequestHandler handler;

    public PayoutRequestedConsumer(PayoutRequestHandler handler) {
        this.handler = handler;
    }

    @KafkaListener(topics = PayoutOutboxRelay.TOPIC, groupId = PayoutRequestHandler.CONSUMER)
    public void consume(
            PayoutRequestedEvent command,
            @Header(name = CorrelationIdFilter.HEADER, required = false) byte[] correlationId
    ) {
        if (correlationId != null) {
            MDC.put(CorrelationIdFilter.MDC_KEY, new String(correlationId, StandardCharsets.UTF_8));
        }
        try {
            handler.handle(command);
        } finally {
            MDC.remove(CorrelationIdFilter.MDC_KEY);
        }
    }
}
