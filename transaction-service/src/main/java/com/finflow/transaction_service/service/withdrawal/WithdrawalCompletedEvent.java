package com.finflow.transaction_service.service.withdrawal;

import com.finflow.transaction_service.event.AccountCacheEviction;

import java.util.List;
import java.util.UUID;

/** Published in-process when a withdrawal is recorded; evicts the cached account after commit. */
public record WithdrawalCompletedEvent(UUID transactionId, UUID accountId) implements AccountCacheEviction {

    @Override
    public List<UUID> accountIds() {
        return List.of(accountId);
    }
}
