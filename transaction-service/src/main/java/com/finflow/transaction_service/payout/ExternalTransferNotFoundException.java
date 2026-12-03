package com.finflow.transaction_service.payout;

import java.util.UUID;

/** No external transfer with this id for the caller (404, whether it exists or not). */
public class ExternalTransferNotFoundException extends RuntimeException {

    public ExternalTransferNotFoundException(UUID id) {
        super("External transfer not found: " + id);
    }
}
