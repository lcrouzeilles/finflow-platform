package com.finflow.transaction_service.idempotency;

import org.springframework.http.ResponseEntity;

import java.util.function.Function;

/**
 * Makes a non-idempotent API call (a POST that moves money) safe to retry:
 * the same Idempotency-Key gets the same response, never a second
 * operation.
 *
 * <p>The operation receives the key it must store with what it creates
 * (the ledger entry's unique idempotency_key), so a retry is caught twice:
 * here, and by the database constraint if this layer ever let it through.
 */
public interface IdempotencyGuard {

    ResponseEntity<?> execute(IdempotentRequest request, Function<String, ResponseEntity<?>> operation);
}
