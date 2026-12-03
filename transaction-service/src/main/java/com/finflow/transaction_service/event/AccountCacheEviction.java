package com.finflow.transaction_service.event;

import java.util.List;
import java.util.UUID;

/**
 * An in-process event after which the cached copies of some accounts are
 * stale. {@link AccountCacheEvictionListener} evicts them once the
 * transaction that changed them has committed.
 */
public interface AccountCacheEviction {

    List<UUID> accountIds();
}
