package com.finflow.transaction_service.service.withdrawal;

import com.finflow.transaction_service.domain.account.Account;
import com.finflow.transaction_service.repository.AccountRepository;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Correct alternative: read without a lock and let the {@code version}
 * column reject the write if someone else updated the account in between.
 * The loser gets an optimistic locking failure at commit and
 * {@link WithdrawalService} retries it with fresh data. No waiting on
 * locks, but retries under contention. Not the production default; the
 * failure lab selects it to compare.
 */
public class OptimisticBalanceWithdrawal implements BalanceWithdrawal {

    private final AccountRepository accountRepository;

    public OptimisticBalanceWithdrawal(AccountRepository accountRepository) {
        this.accountRepository = accountRepository;
    }

    @Override
    public Account debit(UUID accountId, UUID ownerId, BigDecimal amount) {
        Account account = BalanceWithdrawal.requireOwned(
                accountRepository.findById(accountId).orElse(null), accountId, ownerId);
        account.withdraw(amount);
        return accountRepository.save(account);
    }
}
