package com.finflow.transaction_service.lab.case10;

import com.finflow.transaction_service.AbstractIntegrationTest;
import com.finflow.transaction_service.domain.outbox.OutboxEvent;
import com.finflow.transaction_service.lab.LabBreakpoints;
import com.finflow.transaction_service.service.OutboxTracePropagation;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = {
        "finflow.lab.refresh-interval-ms=3600000",
        "finflow.lab.invariant-interval-ms=3600000"
})
@ActiveProfiles({"test", "lab"})
class Case10LabIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private LabBreakpoints breakpoints;

    @Autowired
    private OutboxTracePropagation propagation;

    @AfterEach
    void reset() {
        breakpoints.reset();
        MDC.clear();
    }

    @Test
    void theRelayForgetsTheRequestWhenPropagationIsDropped() {
        MDC.put("correlationId", "req-1");
        OutboxEvent event = new OutboxEvent(UUID.randomUUID(), "TRANSACTION", UUID.randomUUID(), "TRANSFER_COMPLETED", "{}");

        assertThat(propagation.correlationId(event)).isEqualTo("req-1");

        breakpoints.set(Case10Lab.DROP_PROPAGATION, "on");
        assertThat(propagation.correlationId(event)).isNull();
        assertThat(propagation.traceParent(event)).isNull();
    }
}
