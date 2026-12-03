package com.finflow.transaction_service.service.withdrawal;

import com.finflow.transaction_service.domain.account.Account;
import com.finflow.transaction_service.domain.transaction.Transaction;
import com.finflow.transaction_service.domain.transaction.TransactionType;
import com.finflow.transaction_service.exception.AccountNotFoundException;
import com.finflow.transaction_service.exception.IdempotencyKeyConflictException;
import com.finflow.transaction_service.ledger.Journal;
import com.finflow.transaction_service.ledger.LedgerService;
import com.finflow.transaction_service.ledger.SystemAccount;
import com.finflow.transaction_service.repository.AccountRepository;
import com.finflow.transaction_service.repository.TransactionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Withdrawals: money leaving an account to outside the system. The debit
 * and its ledger entry commit together; how the debit is protected from
 * concurrent withdrawals is the {@link BalanceWithdrawal} strategy's job.
 *
 * <p>An optimistic locking failure (another writer changed the account
 * since it was read) is retried with fresh data, up to
 * {@value #MAX_ATTEMPTS} attempts; it only happens with an optimistic
 * strategy. The Idempotency-Key is stored on the ledger entry: a retry
 * with the same key and data returns the original withdrawal.
 */
@Service
public class WithdrawalService {

    static final int MAX_ATTEMPTS = 5;

    private static final Logger log = LoggerFactory.getLogger(WithdrawalService.class);

    private final BalanceWithdrawal balanceWithdrawal;
    private final AccountRepository accountRepository;
    private final TransactionRepository transactionRepository;
    private final ApplicationEventPublisher eventPublisher;
    private final LedgerService ledgerService;
    private final TransactionTemplate transactionTemplate;

    public WithdrawalService(
            BalanceWithdrawal balanceWithdrawal,
            AccountRepository accountRepository,
            TransactionRepository transactionRepository,
            ApplicationEventPublisher eventPublisher,
            LedgerService ledgerService,
            PlatformTransactionManager transactionManager
    ) {
        this.balanceWithdrawal = balanceWithdrawal;
        this.accountRepository = accountRepository;
        this.transactionRepository = transactionRepository;
        this.eventPublisher = eventPublisher;
        this.ledgerService = ledgerService;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    public Withdrawal withdraw(UUID accountId, UUID ownerId, BigDecimal amount, String idempotencyKey) {
        if (ownerId == null) {
            throw new IllegalArgumentException("Authenticated owner ID is required");
        }
        if (accountId == null) {
            throw new IllegalArgumentException("Account ID is required");
        }
        if (amount == null || amount.signum() <= 0) {
            throw new IllegalArgumentException("Amount to be withdrawn must be greater than zero");
        }
        if (idempotencyKey == null || idempotencyKey.isBlank() || idempotencyKey.length() > 100) {
            throw new IllegalArgumentException("Idempotency-Key header is required (at most 100 characters)");
        }

        for (int attempt = 1; ; attempt++) {
            try {
                return transactionTemplate.execute(status ->
                        doWithdraw(accountId, ownerId, amount, idempotencyKey));
            } catch (OptimisticLockingFailureException e) {
                if (attempt >= MAX_ATTEMPTS) {
                    throw e;
                }
                log.debug("Withdrawal on {} lost an optimistic race, attempt {}", accountId, attempt);
            } catch (DataIntegrityViolationException e) {
                // A concurrent request with the same key committed first.
                Transaction winner = transactionRepository.findByIdempotencyKey(idempotencyKey)
                        .orElseThrow(() -> e);
                return replay(winner, accountId, ownerId, amount);
            }
        }
    }

    private Withdrawal doWithdraw(UUID accountId, UUID ownerId, BigDecimal amount, String idempotencyKey) {
        Transaction existing = transactionRepository.findByIdempotencyKey(idempotencyKey).orElse(null);
        if (existing != null) {
            return replay(existing, accountId, ownerId, amount);
        }

        Account account = balanceWithdrawal.debit(accountId, ownerId, amount);

        Transaction entry = Transaction.withdrawal(accountId, amount, account.getCurrency(), idempotencyKey);
        entry.markAsCompleted();
        Transaction saved = transactionRepository.save(entry);
        ledgerService.post(Journal.outbound(saved.getId(), accountId, SystemAccount.WITHDRAWALS_PAYABLE,
                amount, saved.getCurrency()));

        eventPublisher.publishEvent(new WithdrawalCompletedEvent(saved.getId(), accountId));

        log.info("Withdrawal recorded: transactionId={}, accountId={}, amount={} {}",
                saved.getId(), accountId, amount, saved.getCurrency());

        return Withdrawal.of(saved, account.getBalance());
    }

    /** The original withdrawal for a repeated key, only for the same owner and data. */
    private Withdrawal replay(Transaction existing, UUID accountId, UUID ownerId, BigDecimal amount) {
        Account account = accountRepository.findById(existing.getSourceAccountId())
                .filter(a -> a.getOwnerId().equals(ownerId))
                .orElseThrow(() -> new AccountNotFoundException(accountId));
        if (existing.getType() != TransactionType.WITHDRAWAL
                || !existing.getSourceAccountId().equals(accountId)
                || existing.getAmount().compareTo(amount) != 0) {
            throw new IdempotencyKeyConflictException(
                    "Idempotency-Key was already used with different withdrawal data");
        }
        return Withdrawal.of(existing, account.getBalance());
    }
}
