package com.finflow.transaction_service.idempotency;

/** The original request with this Idempotency-Key is still running (409); retry later. */
public class IdempotencyRequestInProgressException extends RuntimeException {

    public IdempotencyRequestInProgressException() {
        super("A request with this Idempotency-Key is still in progress; retry later");
    }
}
