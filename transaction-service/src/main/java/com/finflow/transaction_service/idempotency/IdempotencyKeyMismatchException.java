package com.finflow.transaction_service.idempotency;

/** The Idempotency-Key was already used for a request with different data (422). */
public class IdempotencyKeyMismatchException extends RuntimeException {

    public IdempotencyKeyMismatchException() {
        super("Idempotency-Key was already used with a different request");
    }
}
