package com.finflow.transaction_service.service;

import com.finflow.transaction_service.domain.outbox.OutboxEvent;
import org.springframework.stereotype.Component;

/**
 * Which request an outbox event's publication belongs to: the traceparent
 * and correlation id the event stored when it was written. The publisher
 * restores them, so the Kafka send and every consumer downstream continue
 * the trace and the log correlation of the original HTTP request.
 */
@Component
public class OutboxTracePropagation {

    public String traceParent(OutboxEvent event) {
        return event.getTraceParent();
    }

    public String correlationId(OutboxEvent event) {
        return event.getCorrelationId();
    }
}
