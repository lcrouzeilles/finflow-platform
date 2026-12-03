package com.finflow.transaction_service.service.withdrawal;

import com.finflow.transaction_service.domain.account.Account;
import com.finflow.transaction_service.exception.InsufficientFundsException;
import com.finflow.transaction_service.repository.AccountRepository;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Correct alternative: {@code UPDATE ... SET balance = balance - x WHERE
 * balance >= x}. The database checks and writes in one statement, so no
 * lock is held between a read and a write. Not the production default
 * (transfers lock rows anyway); the failure lab selects it to compare.
 */
public class ConditionalUpdateBalanceWithdrawal implements BalanceWithdrawal {

    private final AccountRepository accountRepository;

    public ConditionalUpdateBalanceWithdrawal(AccountRepository accountRepository) {
        this.accountRepository = accountRepository;
    }

    @Override
    public Account debit(UUID accountId, UUID ownerId, BigDecimal amount) {
        if (amount == null || amount.signum() <= 0) {
            throw new IllegalArgumentException("Amount to be withdrawn must be greater than zero");
        }
        BalanceWithdrawal.requireOwned(accountRepository.findById(accountId).orElse(null), accountId, ownerId);

        if (accountRepository.debitIfCovered(accountId, amount) == 0) {
            Account current = accountRepository.findById(accountId).orElseThrow();
            throw new InsufficientFundsException(amount, current.getBalance());
        }
        return accountRepository.findById(accountId).orElseThrow();
    }
}
