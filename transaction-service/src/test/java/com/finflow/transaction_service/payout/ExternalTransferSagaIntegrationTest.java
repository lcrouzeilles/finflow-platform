package com.finflow.transaction_service.payout;

import com.finflow.transaction_service.AbstractIntegrationTest;
import com.finflow.transaction_service.domain.account.Account;
import com.finflow.transaction_service.event.PayoutRequestedEvent;
import com.finflow.transaction_service.ledger.Journal;
import com.finflow.transaction_service.ledger.LedgerService;
import com.finflow.transaction_service.ledger.SystemAccount;
import com.finflow.transaction_service.payout.bank.BankUnavailableException;
import com.finflow.transaction_service.payout.bank.ExternalBankClient;
import com.finflow.transaction_service.repository.AccountRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.util.UUID;

import static com.finflow.transaction_service.support.Concurrency.uniqueAccountNumber;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The external-transfer saga, step by step, with the bank mocked. */
@SpringBootTest(properties = "finflow.saga.poll-interval-ms=3600000")
@ActiveProfiles("test")
class ExternalTransferSagaIntegrationTest extends AbstractIntegrationTest {

    @MockitoBean
    private ExternalBankClient bank;

    @Autowired
    private ExternalTransferService service;

    @Autowired
    private SagaOrchestrator orchestrator;

    @Autowired
    private PayoutRequestHandler payoutHandler;

    @Autowired
    private ExternalTransferRepository transfers;

    @Autowired
    private AccountRepository accountRepository;

    @Autowired
    private LedgerService ledgerService;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Test
    void aPaidPayoutCompletesTheSaga() {
        UUID owner = UUID.randomUUID();
        UUID account = funded(owner, "100.00");
        when(bank.requestPayout(any())).thenReturn(BankPayoutResult.paid("BANK-1"));

        ExternalTransfer started = start(owner, account, "40.00", "AR-123");
        assertThat(started.getState()).isEqualTo(ExternalTransfer.State.DEBITED);
        assertThat(balance(account)).isEqualByComparingTo("60.00");

        runSteps();
        assertThat(state(started)).isEqualTo(ExternalTransfer.State.PAYOUT_REQUESTED);

        assertThat(payoutHandler.handle(command(started))).isTrue();
        assertThat(state(started)).isEqualTo(ExternalTransfer.State.COMPLETED);
        assertThat(transfers.findById(started.getId()).orElseThrow().getBankReference()).isEqualTo("BANK-1");
        assertThat(ledgerService.ledgerBalance(account)).isEqualByComparingTo("60.00");
    }

    @Test
    void aRejectedPayoutIsCompensatedWithARefund() {
        UUID owner = UUID.randomUUID();
        UUID account = funded(owner, "100.00");
        when(bank.requestPayout(any())).thenReturn(BankPayoutResult.rejected("no such account"));

        ExternalTransfer started = start(owner, account, "40.00", "REJECT-1");
        runSteps();
        payoutHandler.handle(command(started));
        assertThat(state(started)).isEqualTo(ExternalTransfer.State.COMPENSATING);

        runSteps();
        ExternalTransfer failed = transfers.findById(started.getId()).orElseThrow();
        assertThat(failed.getState()).isEqualTo(ExternalTransfer.State.FAILED);
        assertThat(failed.getRefundedAmount()).isEqualByComparingTo("40.00");
        assertThat(failed.getFailureReason()).isEqualTo("no such account");
        assertThat(balance(account)).isEqualByComparingTo("100.00");
        assertThat(ledgerService.ledgerBalance(account)).isEqualByComparingTo("100.00");
    }

    @Test
    void aRedeliveredCommandDoesNotCallTheBankAgain() {
        UUID owner = UUID.randomUUID();
        UUID account = funded(owner, "100.00");
        when(bank.requestPayout(any())).thenReturn(BankPayoutResult.paid("BANK-2"));
        ExternalTransfer started = start(owner, account, "10.00", "AR-1");
        runSteps();
        PayoutRequestedEvent command = command(started);

        assertThat(payoutHandler.handle(command)).isTrue();
        assertThat(payoutHandler.handle(command)).isFalse();

        verify(bank, times(1)).requestPayout(any());
    }

    @Test
    void aBankWithoutDecisionLeavesTheSagaWaitingForARetry() {
        UUID owner = UUID.randomUUID();
        UUID account = funded(owner, "100.00");
        when(bank.requestPayout(any())).thenThrow(new BankUnavailableException("timeout", null));
        ExternalTransfer started = start(owner, account, "10.00", "AR-2");
        runSteps();

        assertThatThrownBy(() -> payoutHandler.handle(command(started))).isInstanceOf(BankUnavailableException.class);
        assertThat(state(started)).isEqualTo(ExternalTransfer.State.PAYOUT_REQUESTED);
    }

    @Test
    void aPayoutWithoutAnswerIsRequestedAgainAfterTheTimeout() {
        UUID owner = UUID.randomUUID();
        UUID account = funded(owner, "100.00");
        ExternalTransfer started = start(owner, account, "10.00", "AR-3");
        runSteps();
        assertThat(state(started)).isEqualTo(ExternalTransfer.State.PAYOUT_REQUESTED);

        // The answer never came (lost to the dead letter topic, say) and the timeout passed.
        jdbc.update("UPDATE external_transfers SET next_attempt_at = now() WHERE id = ?", started.getId());
        runSteps();

        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM outbox_events WHERE aggregate_id = ? AND event_type = 'PAYOUT_REQUESTED'
                """, Integer.class, started.getId())).isEqualTo(2);
        assertThat(state(started)).isEqualTo(ExternalTransfer.State.PAYOUT_REQUESTED);
    }

    @Test
    void theSagaKeepsTheCorrelationIdOfTheRequestThatStartedIt() {
        UUID owner = UUID.randomUUID();
        UUID account = funded(owner, "100.00");
        org.slf4j.MDC.put("correlationId", "req-saga-1");
        try {
            ExternalTransfer started = start(owner, account, "10.00", "AR-4");
            runSteps();
            assertThat(transfers.findById(started.getId()).orElseThrow().getCorrelationId()).isEqualTo("req-saga-1");
            // The payout command written by the orchestrator's later step carries it too.
            assertThat(jdbc.queryForObject("""
                    SELECT correlation_id FROM outbox_events
                     WHERE aggregate_id = ? AND event_type = 'PAYOUT_REQUESTED'
                    """, String.class, started.getId())).isEqualTo("req-saga-1");
        } finally {
            org.slf4j.MDC.remove("correlationId");
        }
    }

    @Test
    void theSameKeyReturnsTheSameSaga() {
        UUID owner = UUID.randomUUID();
        UUID account = funded(owner, "100.00");

        ExternalTransfer first = service.start(owner, account, new BigDecimal("10.00"), "BANK", "AR-9", "k-1");
        ExternalTransfer again = service.start(owner, account, new BigDecimal("10.00"), "BANK", "AR-9", "k-1");

        assertThat(again.getId()).isEqualTo(first.getId());
        assertThat(balance(account)).isEqualByComparingTo("90.00");
    }

    private ExternalTransfer start(UUID owner, UUID account, String amount, String beneficiary) {
        return service.start(owner, account, new BigDecimal(amount), "OTHER BANK", beneficiary,
                "saga-" + UUID.randomUUID());
    }

    private void runSteps() {
        while (orchestrator.runOneStep()) {
            // until no step is due
        }
    }

    private PayoutRequestedEvent command(ExternalTransfer transfer) {
        String payload = jdbc.queryForObject("""
                SELECT payload FROM outbox_events WHERE aggregate_id = ? AND event_type = 'PAYOUT_REQUESTED'
                 ORDER BY created_at DESC LIMIT 1
                """, String.class, transfer.getId());
        return objectMapper.readValue(payload, PayoutRequestedEvent.class);
    }

    private ExternalTransfer.State state(ExternalTransfer transfer) {
        return transfers.findById(transfer.getId()).orElseThrow().getState();
    }

    private BigDecimal balance(UUID account) {
        return accountRepository.findById(account).orElseThrow().getBalance();
    }

    private UUID funded(UUID owner, String amount) {
        Account saved = accountRepository.saveAndFlush(new Account(uniqueAccountNumber(), "USD", owner));
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            Account account = accountRepository.findByIdForUpdate(saved.getId()).orElseThrow();
            account.deposit(new BigDecimal(amount));
            accountRepository.save(account);
            ledgerService.post(Journal.inbound(UUID.randomUUID(), SystemAccount.STRIPE_CLEARING, saved.getId(),
                    new BigDecimal(amount), "USD"));
        });
        return saved.getId();
    }
}
