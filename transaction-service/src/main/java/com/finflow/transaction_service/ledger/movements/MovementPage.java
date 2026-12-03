package com.finflow.transaction_service.ledger.movements;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * A page of movements and the cursor of the next one (null on the last page).
 *
 * @param items newest first
 */
public record MovementPage(List<Movement> items, String nextCursor) {

    /**
     * One journal entry of the account.
     *
     * @param counterpart the other side of the journal: an account id or a
     *                    system account name
     */
    public record Movement(
            UUID journalId,
            UUID entryId,
            String direction,
            BigDecimal amount,
            String currency,
            Instant createdAt,
            String counterpart
    ) {
    }
}
