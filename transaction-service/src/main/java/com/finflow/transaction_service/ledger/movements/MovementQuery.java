package com.finflow.transaction_service.ledger.movements;

import java.util.UUID;

/**
 * Reads one page of an account's movements (its journal entries, newest
 * first). The cursor is opaque to clients: they pass back the
 * {@code nextCursor} of the previous page, so how pages are found is the
 * query's business.
 */
public interface MovementQuery {

    MovementPage page(UUID accountId, int limit, String cursor);
}
