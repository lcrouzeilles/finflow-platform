package com.finflow.transaction_service.idempotency;

import com.finflow.transaction_service.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static com.finflow.transaction_service.support.Concurrency.concurrently;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
class DatabaseIdempotencyGuardIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private DatabaseIdempotencyGuard guard;

    @Autowired
    private JdbcTemplate jdbc;

    private final AtomicInteger executions = new AtomicInteger();

    @Test
    void shouldRunOnceAndReplayTheStoredResponse() {
        IdempotentRequest request = request("fp-1");

        ResponseEntity<?> first = guard.execute(request, this::operation);
        ResponseEntity<?> again = guard.execute(request, this::operation);

        assertThat(executions).hasValue(1);
        assertThat(first.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(again.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(again.getHeaders().getFirst(DatabaseIdempotencyGuard.REPLAYED_HEADER)).isEqualTo("true");
        assertThat(((JsonNode) again.getBody()).path("execution").asInt()).isEqualTo(1);
    }

    @Test
    void shouldRejectTheSameKeyWithAnotherRequest() {
        IdempotentRequest request = request("fp-1");
        guard.execute(request, this::operation);

        assertThatThrownBy(() -> guard.execute(
                new IdempotentRequest(request.ownerId(), request.key(), "fp-2"), this::operation))
                .isInstanceOf(IdempotencyKeyMismatchException.class);
        assertThat(executions).hasValue(1);
    }

    @Test
    void shouldReleaseTheKeyWhenTheOperationFails() {
        IdempotentRequest request = request("fp-1");

        assertThatThrownBy(() -> guard.execute(request, key -> {
            throw new IllegalStateException("boom");
        })).isInstanceOf(IllegalStateException.class);

        guard.execute(request, this::operation);
        assertThat(executions).hasValue(1);
    }

    @Test
    void shouldAnswerConflictWhileTheOriginalIsRunning() throws Exception {
        IdempotentRequest request = request("fp-1");

        List<Throwable> results = concurrently(2, () -> guard.execute(request, key -> {
            sleep(500);
            return operation(key);
        }));

        assertThat(executions).hasValue(1);
        assertThat(results).filteredOn(r -> r != null)
                .singleElement().isInstanceOf(IdempotencyRequestInProgressException.class);
    }

    @Test
    void shouldTakeOverAClaimAbandonedByACrash() {
        IdempotentRequest request = request("fp-1");
        jdbc.update("""
                INSERT INTO idempotency_keys (owner_id, idempotency_key, request_hash, status, created_at, updated_at)
                VALUES (?, ?, ?, 'IN_PROGRESS', now() - interval '5 minutes', now() - interval '5 minutes')
                """, request.ownerId(), request.key(), request.fingerprint());

        ResponseEntity<?> response = guard.execute(request, this::operation);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(executions).hasValue(1);
    }

    @Test
    void shouldScopeKeysToTheirOwner() {
        IdempotentRequest request = request("fp-1");
        guard.execute(request, this::operation);

        guard.execute(new IdempotentRequest(UUID.randomUUID(), request.key(), "fp-1"), this::operation);

        assertThat(executions).hasValue(2);
    }

    private ResponseEntity<?> operation(String key) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(Map.of("execution", executions.incrementAndGet(), "key", key));
    }

    private static IdempotentRequest request(String fingerprint) {
        return new IdempotentRequest(UUID.randomUUID(), "key-" + UUID.randomUUID(), fingerprint);
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
