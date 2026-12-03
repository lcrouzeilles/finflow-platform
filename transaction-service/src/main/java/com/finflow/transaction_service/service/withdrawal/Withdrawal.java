package com.finflow.transaction_service.service.withdrawal;

import com.finflow.transaction_service.domain.transaction.Transaction;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** A recorded withdrawal and the account balance after it. */
public record Withdrawal(
        UUID transactionId,
        UUID accountId,
        BigDecimal amount,
        String currency,
        BigDecimal balance,
        Instant createdAt
) {

    static Withdrawal of(Transaction entry, BigDecimal balance) {
        return new Withdrawal(entry.getId(), entry.getSourceAccountId(), entry.getAmount(),
                entry.getCurrency(), balance, entry.getCreatedAt());
    }
}
