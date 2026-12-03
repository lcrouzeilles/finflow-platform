package com.finflow.transaction_service.event;

import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Evicts the accounts named by an {@link AccountCacheEviction} event after
 * commit, synchronously ({@link Cache#evictIfPresent}; see
 * {@link TransferCacheListener} for why not {@code evict}).
 */
@Component
public class AccountCacheEvictionListener {

    private final CacheManager cacheManager;

    public AccountCacheEvictionListener(CacheManager cacheManager) {
        this.cacheManager = cacheManager;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void evict(AccountCacheEviction event) {
        Cache cache = cacheManager.getCache("accounts");
        if (cache != null) {
            event.accountIds().forEach(cache::evictIfPresent);
        }
    }
}
