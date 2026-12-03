package com.finflow.transaction_service.ledger.movements;

import com.finflow.transaction_service.cache.RedisAvailability;
import com.finflow.transaction_service.service.AccountService;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.stereotype.Service;

import java.util.UUID;

/**
 * An account's movements, for its owner. The first page at the default
 * size, what an app shows on every visit, is cached in Redis; it is
 * evicted with the account whenever money moves (see
 * AccountCacheEvictionListener). Deeper pages always come from the index.
 */
@Service
public class MovementService {

    public static final String CACHE = "movements";
    public static final int DEFAULT_LIMIT = 20;
    public static final int MAX_LIMIT = 200;

    private final AccountService accountService;
    private final MovementQuery query;
    private final CacheManager cacheManager;
    private final RedisAvailability redisAvailability;

    public MovementService(
            AccountService accountService,
            MovementQuery query,
            CacheManager cacheManager,
            RedisAvailability redisAvailability
    ) {
        this.accountService = accountService;
        this.query = query;
        this.cacheManager = cacheManager;
        this.redisAvailability = redisAvailability;
    }

    public MovementPage page(UUID accountId, UUID ownerId, Integer limit, String cursor) {
        int size = limit == null ? DEFAULT_LIMIT : limit;
        if (size < 1 || size > MAX_LIMIT) {
            throw new IllegalArgumentException("limit must be between 1 and " + MAX_LIMIT);
        }
        accountService.getOwnedAccount(accountId, ownerId);

        boolean cacheable = cursor == null && size == DEFAULT_LIMIT && cacheEnabled();
        Cache cache = cacheable && redisAvailability.isAvailable() ? cacheManager.getCache(CACHE) : null;
        if (cache != null) {
            try {
                MovementPage cached = cache.get(accountId, MovementPage.class);
                if (cached != null) {
                    return cached;
                }
            } catch (RuntimeException e) {
                redisAvailability.markFailure();
                cache = null;
            }
        }
        MovementPage page = query.page(accountId, size, cursor);
        if (cache != null) {
            try {
                cache.put(accountId, page);
            } catch (RuntimeException e) {
                redisAvailability.markFailure();
            }
        }
        return page;
    }

    /** Always true in production; the failure lab can switch the cache off. */
    protected boolean cacheEnabled() {
        return true;
    }
}
