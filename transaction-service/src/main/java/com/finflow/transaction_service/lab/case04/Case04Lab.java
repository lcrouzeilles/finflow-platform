package com.finflow.transaction_service.lab.case04;

import com.finflow.transaction_service.idempotency.DatabaseIdempotencyGuard;
import com.finflow.transaction_service.idempotency.IdempotencyGuard;
import com.finflow.transaction_service.lab.LabBreakpoint;
import com.finflow.transaction_service.lab.LabBreakpoints;
import com.finflow.transaction_service.lab.LabInvariant;
import com.finflow.transaction_service.lab.LabOnly;
import com.finflow.transaction_service.lab.LabPreset;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.Map;
import java.util.UUID;

/**
 * Case 4 (idempotency in the API): the client does not get an answer and
 * sends the same POST again.
 *
 * <ul>
 *   <li>{@code api.idempotency-off}: the server ignores the Idempotency-Key,
 *       as an API without one would. Every retry is a new operation; the
 *       ledger gets a fresh key each time, so not even its unique constraint
 *       can tell. Each bypass is recorded so the damage can be counted.</li>
 *   <li>{@code api.response-delay-ms}: the response to a money-moving POST
 *       is held back after the operation committed, so a client with a
 *       shorter timeout gives up and retries something that already
 *       happened.</li>
 * </ul>
 */
@LabOnly
@Configuration
public class Case04Lab {

    static final String IDEMPOTENCY_OFF = "api.idempotency-off";
    static final String RESPONSE_DELAY = "api.response-delay-ms";

    @Bean
    LabBreakpoint idempotencyOff() {
        return LabBreakpoint.toggle(IDEMPOTENCY_OFF, 4,
                "El servidor ignora el header Idempotency-Key: cada reintento del cliente es una operación nueva.");
    }

    @Bean
    LabBreakpoint responseDelay() {
        return LabBreakpoint.slider(RESPONSE_DELAY, 4,
                "Demora la respuesta de retiros y pagos externos después de confirmarlos. Un cliente con timeout "
                        + "más corto se rinde y reintenta algo que ya ocurrió.",
                0, 10_000);
    }

    @Bean
    LabPreset case4NoIdempotency() {
        return new LabPreset("case-4-no-idempotency",
                "Respuestas lentas y sin idempotency key: los reintentos duplican operaciones",
                Map.of(IDEMPOTENCY_OFF, "on", RESPONSE_DELAY, "2000"));
    }

    @Bean
    LabPreset case4SlowButIdempotent() {
        return new LabPreset("case-4-slow-but-idempotent",
                "Respuestas lentas con la idempotency key activa: los reintentos se reconocen",
                Map.of(RESPONSE_DELAY, "2000"));
    }

    /** Extra executions: requests the client sent once but the server ran more than once. */
    @Bean
    LabInvariant duplicateOperations() {
        return LabInvariant.sql("duplicate_operations", 4,
                "Operaciones ejecutadas de más para un mismo Idempotency-Key", """
                SELECT coalesce(sum(n - 1), 0) FROM (
                    SELECT count(*) AS n FROM lab.idempotency_bypass GROUP BY owner_id, client_key
                ) keys
                """);
    }

    @Bean
    @Primary
    IdempotencyGuard labIdempotencyGuard(
            LabBreakpoints breakpoints,
            DatabaseIdempotencyGuard production,
            JdbcTemplate jdbc
    ) {
        return (request, operation) -> {
            if (!breakpoints.isOn(IDEMPOTENCY_OFF)) {
                return production.execute(request, operation);
            }
            // BROKEN: no claim, no stored response, and a key nobody will ever repeat.
            String effectiveKey = "lab-noidem-" + UUID.randomUUID();
            jdbc.update("INSERT INTO lab.idempotency_bypass (owner_id, client_key, effective_key) VALUES (?, ?, ?)",
                    request.ownerId(), request.key(), effectiveKey);
            return operation.apply(effectiveKey);
        };
    }
}
