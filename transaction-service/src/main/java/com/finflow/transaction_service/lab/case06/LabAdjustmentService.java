package com.finflow.transaction_service.lab.case06;

import com.finflow.transaction_service.lab.LabBreakpoints;
import com.finflow.transaction_service.ledger.AdjustmentService;
import com.finflow.transaction_service.ledger.LedgerService;
import com.finflow.transaction_service.repository.AccountRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * With {@code ledger.admin-direct-adjust} on, BROKEN: an operator's
 * correction rewrites the balance in place. No journal, no audit row; the
 * next reconciliation finds a balance its entries do not explain.
 */
class LabAdjustmentService extends AdjustmentService {

    private static final Logger log = LoggerFactory.getLogger(LabAdjustmentService.class);

    private final JdbcTemplate jdbc;
    private final LabBreakpoints breakpoints;
    private final CacheManager cacheManager;

    LabAdjustmentService(
            AccountRepository accountRepository,
            LedgerService ledgerService,
            JdbcTemplate jdbc,
            ApplicationEventPublisher eventPublisher,
            LabBreakpoints breakpoints,
            CacheManager cacheManager
    ) {
        super(accountRepository, ledgerService, jdbc, eventPublisher);
        this.jdbc = jdbc;
        this.breakpoints = breakpoints;
        this.cacheManager = cacheManager;
    }

    @Override
    @Transactional
    public Adjustment adjust(UUID accountId, BigDecimal amount, String reason, String operator) {
        if (!breakpoints.isOn(Case06Lab.DIRECT_ADJUST)) {
            return super.adjust(accountId, amount, reason, operator);
        }
        validate(amount, reason, operator);
        jdbc.update("UPDATE accounts SET balance = balance + ? WHERE id = ?", amount, accountId);
        Cache cache = cacheManager.getCache("accounts");
        if (cache != null) {
            cache.evictIfPresent(accountId);
        }
        BigDecimal balance = jdbc.queryForObject("SELECT balance FROM accounts WHERE id = ?",
                BigDecimal.class, accountId);
        log.warn("LAB: balance of {} changed by {} with a direct UPDATE (ledger.admin-direct-adjust)",
                accountId, amount);
        return new Adjustment(null, accountId, amount, balance);
    }
}
