package com.finflow.transaction_service.lab.case05;

import com.finflow.transaction_service.domain.account.Account;
import com.finflow.transaction_service.exception.AccountNotFoundException;
import com.finflow.transaction_service.exception.InsufficientFundsException;
import com.finflow.transaction_service.lab.LabBreakpoints;
import com.finflow.transaction_service.repository.AccountRepository;
import com.finflow.transaction_service.service.withdrawal.BalanceWithdrawal;
import com.finflow.transaction_service.service.withdrawal.ConditionalUpdateBalanceWithdrawal;
import com.finflow.transaction_service.service.withdrawal.OptimisticBalanceWithdrawal;
import com.finflow.transaction_service.service.withdrawal.PessimisticBalanceWithdrawal;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

/**
 * Chooses the withdrawal strategy from {@code withdraw.lock-strategy}. The
 * three correct ones are production classes; {@code none} is the broken
 * read-check-write below.
 */
class LabBalanceWithdrawal implements BalanceWithdrawal {

    private final LabBreakpoints breakpoints;
    private final PessimisticBalanceWithdrawal pessimistic;
    private final ConditionalUpdateBalanceWithdrawal conditional;
    private final OptimisticBalanceWithdrawal optimistic;
    private final AccountRepository accountRepository;
    private final JdbcTemplate jdbc;

    LabBalanceWithdrawal(
            LabBreakpoints breakpoints,
            PessimisticBalanceWithdrawal pessimistic,
            AccountRepository accountRepository,
            JdbcTemplate jdbc
    ) {
        this.breakpoints = breakpoints;
        this.pessimistic = pessimistic;
        this.conditional = new ConditionalUpdateBalanceWithdrawal(accountRepository);
        this.optimistic = new OptimisticBalanceWithdrawal(accountRepository);
        this.accountRepository = accountRepository;
        this.jdbc = jdbc;
    }

    @Override
    public Account debit(UUID accountId, UUID ownerId, BigDecimal amount) {
        return switch (breakpoints.value(Case05Lab.LOCK_STRATEGY)) {
            case "none" -> readCheckWrite(accountId, ownerId, amount);
            case "conditional" -> conditional.debit(accountId, ownerId, amount);
            case "optimistic" -> optimistic.debit(accountId, ownerId, amount);
            default -> pessimistic.debit(accountId, ownerId, amount);
        };
    }

    /**
     * BROKEN: the classic lost update. Reads the balance, validates it,
     * pauses, and writes back the balance it computed, with no lock and no
     * version check. Two concurrent withdrawals both pass the check against
     * the same balance, and the second write overwrites the first: both are
     * recorded in the ledger, but only one is reflected in the balance (or
     * the account goes negative). Written with plain SQL because the entity's
     * version column would otherwise catch it.
     */
    private Account readCheckWrite(UUID accountId, UUID ownerId, BigDecimal amount) {
        Map<String, Object> row;
        try {
            row = jdbc.queryForMap("SELECT owner_id, balance FROM accounts WHERE id = ?", accountId);
        } catch (EmptyResultDataAccessException e) {
            throw new AccountNotFoundException(accountId);
        }
        if (!ownerId.equals(row.get("owner_id"))) {
            throw new AccountNotFoundException(accountId);
        }
        BigDecimal balance = (BigDecimal) row.get("balance");
        if (amount.compareTo(balance) > 0) {
            throw new InsufficientFundsException(amount, balance);
        }

        Case05Lab.pause(breakpoints);

        jdbc.update("UPDATE accounts SET balance = ? WHERE id = ?", balance.subtract(amount), accountId);
        return accountRepository.findById(accountId).orElseThrow();
    }
}
