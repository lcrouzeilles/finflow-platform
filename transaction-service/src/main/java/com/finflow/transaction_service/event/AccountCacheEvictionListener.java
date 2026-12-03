package com.finflow.transaction_service.event;

import com.finflow.transaction_service.ledger.movements.MovementService;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Evicts the accounts named by an {@link AccountCacheEviction} event, and
 * their cached first page of movements, after commit, synchronously
 * ({@link Cache#evictIfPresent}; see {@link TransferCacheListener} for why
 * not {@code evict}).
 */
@Component
public class AccountCacheEvictionListener {

    private final CacheManager cacheManager;

    public AccountCacheEvictionListener(CacheManager cacheManager) {
        this.cacheManager = cacheManager;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void evict(AccountCacheEviction event) {
        for (String name : new String[]{"accounts", MovementService.CACHE}) {
            Cache cache = cacheManager.getCache(name);
            if (cache != null) {
                event.accountIds().forEach(cache::evictIfPresent);
            }
        }
    }
}
