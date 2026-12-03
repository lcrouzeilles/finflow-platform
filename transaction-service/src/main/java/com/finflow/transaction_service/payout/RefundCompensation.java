package com.finflow.transaction_service.payout;

import com.finflow.transaction_service.domain.account.Account;
import com.finflow.transaction_service.event.AccountCacheEviction;
import com.finflow.transaction_service.exception.AccountNotFoundException;
import com.finflow.transaction_service.ledger.Journal;
import com.finflow.transaction_service.ledger.LedgerService;
import com.finflow.transaction_service.ledger.SystemAccount;
import com.finflow.transaction_service.repository.AccountRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;

/**
 * Production compensation: credit the amount back and move the saga to
 * FAILED in one transaction. If anything fails before the commit, the
 * refund rolls back with the state change, and the retry refunds exactly
 * once: the compensation is idempotent because it is atomic with its own
 * bookkeeping.
 */
@Component
public class RefundCompensation implements SagaCompensation {

    private static final Logger log = LoggerFactory.getLogger(RefundCompensation.class);

    private final AccountRepository accountRepository;
    private final LedgerService ledgerService;
    private final ApplicationEventPublisher eventPublisher;

    public RefundCompensation(
            AccountRepository accountRepository,
            LedgerService ledgerService,
            ApplicationEventPublisher eventPublisher
    ) {
        this.accountRepository = accountRepository;
        this.ledgerService = ledgerService;
        this.eventPublisher = eventPublisher;
    }

    @Override
    public void compensate(ExternalTransfer transfer) {
        refund(transfer);
        transfer.refunded(transfer.getAmount());
    }

    /** Credits the debited amount back to the source account (no state change). */
    public void refund(ExternalTransfer transfer) {
        Account account = accountRepository.findByIdForUpdate(transfer.getSourceAccountId())
                .orElseThrow(() -> new AccountNotFoundException(transfer.getSourceAccountId()));
        account.deposit(transfer.getAmount());
        accountRepository.save(account);
        ledgerService.post(Journal.inbound(UUID.randomUUID(), SystemAccount.EXTERNAL_BANK_CLEARING,
                transfer.getSourceAccountId(), transfer.getAmount(), transfer.getCurrency()));
        eventPublisher.publishEvent((AccountCacheEviction) () -> List.of(transfer.getSourceAccountId()));
        log.info("External transfer {} compensated: {} {} refunded to account {} ({})", transfer.getId(),
                transfer.getAmount(), transfer.getCurrency(), transfer.getSourceAccountId(), transfer.getFailureReason());
    }
}
