package com.finflow.transaction_service.service;

import com.finflow.transaction_service.domain.account.Account;
import com.finflow.transaction_service.exception.AccountNotFoundException;
import com.finflow.transaction_service.repository.AccountRepository;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Locks the two accounts of a transfer ({@code SELECT ... FOR UPDATE}).
 * Always in ascending id order, whatever the transfer's direction: a
 * transfer A to B and a concurrent B to A then wait for each other instead
 * of each holding one lock and waiting for the other (a deadlock).
 */
@Component
public class AccountLocker {

    private final AccountRepository accountRepository;

    public AccountLocker(AccountRepository accountRepository) {
        this.accountRepository = accountRepository;
    }

    public LockedPair lockForTransfer(UUID sourceId, UUID destinationId) {
        if (sourceId.compareTo(destinationId) < 0) {
            Account source = lock(sourceId);
            return new LockedPair(source, lock(destinationId));
        }
        Account destination = lock(destinationId);
        return new LockedPair(lock(sourceId), destination);
    }

    protected Account lock(UUID accountId) {
        return accountRepository.findByIdForUpdate(accountId)
                .orElseThrow(() -> new AccountNotFoundException(accountId));
    }

    public record LockedPair(Account source, Account destination) {
    }
}
