package com.finflow.transaction_service.ledger;

import com.finflow.transaction_service.domain.account.Account;
import com.finflow.transaction_service.event.AccountCacheEviction;
import com.finflow.transaction_service.exception.AccountNotFoundException;
import com.finflow.transaction_service.repository.AccountRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Manual balance corrections by an operator. A correction is a new journal
 * against {@link SystemAccount#MANUAL_ADJUSTMENTS} plus an audit row with
 * its reason and author, never an UPDATE of the balance: afterwards the
 * balance can still be explained line by line, and reconciliation still
 * agrees.
 */
@Service
public class AdjustmentService {

    private static final Logger log = LoggerFactory.getLogger(AdjustmentService.class);

    private final AccountRepository accountRepository;
    private final LedgerService ledgerService;
    private final JdbcTemplate jdbc;
    private final ApplicationEventPublisher eventPublisher;

    public AdjustmentService(
            AccountRepository accountRepository,
            LedgerService ledgerService,
            JdbcTemplate jdbc,
            ApplicationEventPublisher eventPublisher
    ) {
        this.accountRepository = accountRepository;
        this.ledgerService = ledgerService;
        this.jdbc = jdbc;
        this.eventPublisher = eventPublisher;
    }

    /**
     * Adds {@code amount} (negative to remove money) to the account.
     *
     * @throws com.finflow.transaction_service.exception.InsufficientFundsException
     *         when a negative adjustment would leave the balance below zero
     */
    @Transactional
    public Adjustment adjust(UUID accountId, BigDecimal amount, String reason, String operator) {
        validate(amount, reason, operator);
        Account account = accountRepository.findByIdForUpdate(accountId)
                .orElseThrow(() -> new AccountNotFoundException(accountId));

        UUID journalId = UUID.randomUUID();
        if (amount.signum() > 0) {
            account.deposit(amount);
            ledgerService.post(Journal.inbound(journalId, SystemAccount.MANUAL_ADJUSTMENTS, accountId,
                    amount, account.getCurrency()));
        } else {
            account.withdraw(amount.negate());
            ledgerService.post(Journal.outbound(journalId, accountId, SystemAccount.MANUAL_ADJUSTMENTS,
                    amount.negate(), account.getCurrency()));
        }
        accountRepository.save(account);
        jdbc.update("""
                INSERT INTO ledger_adjustments (journal_id, account_id, amount, reason, operator, created_at)
                VALUES (?, ?, ?, ?, ?, ?)
                """, journalId, accountId, amount, reason, operator, Timestamp.from(Instant.now()));
        eventPublisher.publishEvent((AccountCacheEviction) () -> List.of(accountId));

        log.warn("Manual adjustment of {} {} on account {} by {}: {}",
                amount, account.getCurrency(), accountId, operator, reason);
        return new Adjustment(journalId, accountId, amount, account.getBalance());
    }

    protected static void validate(BigDecimal amount, String reason, String operator) {
        if (amount == null || amount.signum() == 0) {
            throw new IllegalArgumentException("Adjustment amount must not be zero");
        }
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("An adjustment needs a reason");
        }
        if (operator == null || operator.isBlank()) {
            throw new IllegalArgumentException("An adjustment needs an operator");
        }
    }

    /** @param journalId null when no journal was posted (never in production) */
    public record Adjustment(UUID journalId, UUID accountId, BigDecimal amount, BigDecimal balance) {
    }
}
