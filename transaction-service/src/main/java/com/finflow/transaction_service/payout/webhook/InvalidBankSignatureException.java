package com.finflow.transaction_service.payout.webhook;

/** A bank webhook whose signature cannot be trusted (400; nothing processed). */
public class InvalidBankSignatureException extends RuntimeException {

    public InvalidBankSignatureException(String message) {
        super(message);
    }
}
