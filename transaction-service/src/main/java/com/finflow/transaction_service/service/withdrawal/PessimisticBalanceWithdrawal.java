package com.finflow.transaction_service.service.withdrawal;

import com.finflow.transaction_service.domain.account.Account;
import com.finflow.transaction_service.repository.AccountRepository;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Production strategy: {@code SELECT ... FOR UPDATE} on the account row,
 * then the domain rule ({@link Account#withdraw}). A second withdrawal
 * waits for the first to commit and then sees the new balance.
 */
@Component
public class PessimisticBalanceWithdrawal implements BalanceWithdrawal {

    private final AccountRepository accountRepository;

    public PessimisticBalanceWithdrawal(AccountRepository accountRepository) {
        this.accountRepository = accountRepository;
    }

    @Override
    public Account debit(UUID accountId, UUID ownerId, BigDecimal amount) {
        Account account = BalanceWithdrawal.requireOwned(
                accountRepository.findByIdForUpdate(accountId).orElse(null), accountId, ownerId);
        account.withdraw(amount);
        return accountRepository.save(account);
    }
}
