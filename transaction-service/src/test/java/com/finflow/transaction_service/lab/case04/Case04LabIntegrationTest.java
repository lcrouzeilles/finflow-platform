package com.finflow.transaction_service.lab.case04;

import com.finflow.transaction_service.AbstractIntegrationTest;
import com.finflow.transaction_service.idempotency.IdempotencyGuard;
import com.finflow.transaction_service.idempotency.IdempotentRequest;
import com.finflow.transaction_service.lab.LabBreakpoints;
import com.finflow.transaction_service.lab.LabInvariantChecker;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = {
        "finflow.lab.refresh-interval-ms=3600000",
        "finflow.lab.invariant-interval-ms=3600000"
})
@ActiveProfiles({"test", "lab"})
class Case04LabIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private LabBreakpoints breakpoints;

    @Autowired
    private IdempotencyGuard guard;

    @Autowired
    private LabInvariantChecker invariants;

    @AfterEach
    void reset() {
        breakpoints.reset();
    }

    @Test
    void withIdempotencyOffEveryRetryIsANewOperation() {
        breakpoints.set(Case04Lab.IDEMPOTENCY_OFF, "on");
        double before = duplicates();
        IdempotentRequest request = new IdempotentRequest(UUID.randomUUID(), "retry-" + UUID.randomUUID(), "fp");
        Set<String> keysSeenByTheOperation = new HashSet<>();

        for (int i = 0; i < 3; i++) {
            guard.execute(request, key -> {
                keysSeenByTheOperation.add(key);
                return ResponseEntity.ok().build();
            });
        }

        assertThat(keysSeenByTheOperation).hasSize(3).doesNotContain(request.key());
        assertThat(duplicates()).isEqualTo(before + 2);
    }

    @Test
    void inProductionModeRetriesAreRecognised() {
        IdempotentRequest request = new IdempotentRequest(UUID.randomUUID(), "retry-" + UUID.randomUUID(), "fp");
        Set<String> keysSeenByTheOperation = new HashSet<>();

        for (int i = 0; i < 3; i++) {
            guard.execute(request, key -> {
                keysSeenByTheOperation.add(key);
                return ResponseEntity.ok().build();
            });
        }

        assertThat(keysSeenByTheOperation).containsExactly(request.key());
    }

    private double duplicates() {
        return invariants.check().stream()
                .filter(r -> r.invariant().name().equals("duplicate_operations"))
                .findFirst().orElseThrow().value();
    }
}
