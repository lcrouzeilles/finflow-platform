package com.finflow.transaction_service.payout;

import com.finflow.transaction_service.domain.account.Account;
import com.finflow.transaction_service.event.AccountCacheEviction;
import com.finflow.transaction_service.exception.AccountNotFoundException;
import com.finflow.transaction_service.exception.IdempotencyKeyConflictException;
import com.finflow.transaction_service.ledger.Journal;
import com.finflow.transaction_service.ledger.LedgerService;
import com.finflow.transaction_service.ledger.SystemAccount;
import com.finflow.transaction_service.repository.AccountRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * Starts external transfers (the saga's first step, the debit, in the same
 * transaction that creates it) and records the payout's outcome, which
 * moves the saga to COMPLETED or to COMPENSATING.
 */
@Service
public class ExternalTransferService {

    private static final Logger log = LoggerFactory.getLogger(ExternalTransferService.class);

    private final ExternalTransferRepository transfers;
    private final AccountRepository accountRepository;
    private final LedgerService ledgerService;
    private final ApplicationEventPublisher eventPublisher;

    public ExternalTransferService(
            ExternalTransferRepository transfers,
            AccountRepository accountRepository,
            LedgerService ledgerService,
            ApplicationEventPublisher eventPublisher
    ) {
        this.transfers = transfers;
        this.accountRepository = accountRepository;
        this.ledgerService = ledgerService;
        this.eventPublisher = eventPublisher;
    }

    /**
     * Debits the source account and creates the saga in DEBITED; the
     * orchestrator takes it from there. The same owner and key return the
     * existing saga.
     */
    @Transactional
    public ExternalTransfer start(
            UUID ownerId, UUID sourceAccountId, BigDecimal amount,
            String beneficiaryBank, String beneficiaryAccount, String idempotencyKey
    ) {
        ExternalTransfer existing = transfers.findByOwnerIdAndIdempotencyKey(ownerId, idempotencyKey).orElse(null);
        if (existing != null) {
            if (!existing.getSourceAccountId().equals(sourceAccountId) || existing.getAmount().compareTo(amount) != 0) {
                throw new IdempotencyKeyConflictException(
                        "Idempotency-Key was already used with different external transfer data");
            }
            return existing;
        }

        Account account = accountRepository.findByIdForUpdate(sourceAccountId)
                .filter(a -> a.getOwnerId().equals(ownerId))
                .orElseThrow(() -> new AccountNotFoundException(sourceAccountId));
        account.withdraw(amount);
        accountRepository.save(account);

        ExternalTransfer transfer = transfers.save(ExternalTransfer.debited(UUID.randomUUID(), ownerId,
                sourceAccountId, amount, account.getCurrency(), beneficiaryBank, beneficiaryAccount, idempotencyKey));
        ledgerService.post(Journal.outbound(transfer.getId(), sourceAccountId, SystemAccount.EXTERNAL_BANK_CLEARING,
                amount, account.getCurrency()));
        eventPublisher.publishEvent((AccountCacheEviction) () -> List.of(sourceAccountId));

        log.info("External transfer {} started: {} {} from account {} to {} at {}", transfer.getId(), amount,
                account.getCurrency(), sourceAccountId, beneficiaryAccount, beneficiaryBank);
        return transfer;
    }

    @Transactional(readOnly = true)
    public ExternalTransfer get(UUID id, UUID ownerId) {
        return transfers.findById(id)
                .filter(t -> t.getOwnerId().equals(ownerId))
                .orElseThrow(() -> new ExternalTransferNotFoundException(id));
    }

    /**
     * The payout service's reply. Ignored (and logged) when the saga is no
     * longer waiting for it, as with a duplicate or late reply.
     */
    @Transactional
    public void payoutResult(UUID id, BankPayoutResult result) {
        ExternalTransfer transfer = transfers.findByIdForUpdate(id)
                .orElseThrow(() -> new ExternalTransferNotFoundException(id));
        boolean applied = result.paid() ? transfer.paid(result.reference()) : transfer.rejected(result.reason());
        if (!applied) {
            log.warn("Payout result for external transfer {} ignored: saga is {}", id, transfer.getState());
            return;
        }
        log.info("External transfer {} payout {}: {}", id, result.paid() ? "paid" : "rejected",
                result.paid() ? result.reference() : result.reason());
    }
}
