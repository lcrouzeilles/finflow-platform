package com.finflow.transaction_service.service.withdrawal;

import com.finflow.transaction_service.domain.account.Account;
import com.finflow.transaction_service.exception.AccountNotFoundException;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Debits an account for a withdrawal, inside the caller's database
 * transaction, without ever letting two concurrent withdrawals both spend
 * the same money (a lost update).
 *
 * <p>Production uses {@link PessimisticBalanceWithdrawal}, the same row lock
 * transfers take. {@link ConditionalUpdateBalanceWithdrawal} and
 * {@link OptimisticBalanceWithdrawal} are the guide's other two correct
 * answers; the failure lab can switch to them to compare their cost.
 */
public interface BalanceWithdrawal {

    /**
     * Debits {@code amount} from an account owned by {@code ownerId} and
     * returns the account with its new balance.
     *
     * @throws AccountNotFoundException when the account does not exist or
     *         belongs to someone else (indistinguishable on purpose)
     * @throws com.finflow.transaction_service.exception.InsufficientFundsException
     *         when the balance does not cover the amount
     */
    Account debit(UUID accountId, UUID ownerId, BigDecimal amount);

    static Account requireOwned(Account account, UUID accountId, UUID ownerId) {
        if (account == null || !account.getOwnerId().equals(ownerId)) {
            throw new AccountNotFoundException(accountId);
        }
        return account;
    }
}
