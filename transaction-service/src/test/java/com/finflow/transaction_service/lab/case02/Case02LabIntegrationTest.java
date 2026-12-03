package com.finflow.transaction_service.lab.case02;

import com.finflow.transaction_service.AbstractIntegrationTest;
import com.finflow.transaction_service.domain.account.Account;
import com.finflow.transaction_service.event.PayoutRequestedEvent;
import com.finflow.transaction_service.lab.LabBreakpoints;
import com.finflow.transaction_service.lab.LabInvariantChecker;
import com.finflow.transaction_service.payout.BankPayoutResult;
import com.finflow.transaction_service.payout.ExternalTransfer;
import com.finflow.transaction_service.payout.ExternalTransferRepository;
import com.finflow.transaction_service.payout.ExternalTransferService;
import com.finflow.transaction_service.payout.PayoutRequestHandler;
import com.finflow.transaction_service.payout.SagaOrchestrator;
import com.finflow.transaction_service.payout.bank.BankUnavailableException;
import com.finflow.transaction_service.payout.bank.HttpExternalBankClient;
import com.finflow.transaction_service.repository.AccountRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.util.UUID;

import static com.finflow.transaction_service.support.Concurrency.uniqueAccountNumber;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SpringBootTest(properties = {
        "finflow.lab.refresh-interval-ms=3600000",
        "finflow.lab.invariant-interval-ms=3600000",
        "finflow.saga.poll-interval-ms=3600000"
})
@ActiveProfiles({"test", "lab"})
class Case02LabIntegrationTest extends AbstractIntegrationTest {

    @MockitoBean
    private HttpExternalBankClient bank;

    @Autowired
    private LabBreakpoints breakpoints;

    @Autowired
    private PayoutRequestHandler handler;

    @Autowired
    private ExternalTransferService service;

    @Autowired
    private SagaOrchestrator orchestrator;

    @Autowired
    private ExternalTransferRepository transfers;

    @Autowired
    private AccountRepository accountRepository;

    @Autowired
    private LabInvariantChecker invariants;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private ObjectMapper objectMapper;

    @AfterEach
    void reset() {
        breakpoints.reset();
    }

    @Test
    void anIdempotentConsumerIgnoresTheRedelivery() {
        breakpoints.set(Case02Lab.CRASH_BEFORE_ACK, "on");
        when(bank.requestPayout(any(), anyString())).thenReturn(BankPayoutResult.paid("BANK-1"));
        double before = invariant("duplicate_payouts");
        PayoutRequestedEvent command = waitingSaga();

        assertThatThrownBy(() -> handler.handle(command)).hasMessageContaining("crash before the ack");
        assertThat(handler.handle(command)).isFalse();

        verify(bank, times(1)).requestPayout(any(), anyString());
        assertThat(invariant("duplicate_payouts")).isEqualTo(before);
        assertThat(state(command)).isEqualTo(ExternalTransfer.State.COMPLETED);
    }

    @Test
    void aConsumerWithoutDedupPaysTheRedeliveryAgain() {
        breakpoints.set(Case02Lab.NO_DEDUP, "on");
        breakpoints.set(Case02Lab.CRASH_BEFORE_ACK, "on");
        when(bank.requestPayout(any(), anyString())).thenReturn(BankPayoutResult.paid("BANK-2"));
        double before = invariant("duplicate_payouts");
        PayoutRequestedEvent command = waitingSaga();

        assertThatThrownBy(() -> handler.handle(command)).hasMessageContaining("crash before the ack");
        handler.handle(command);

        verify(bank, times(2)).requestPayout(any(), anyString());
        assertThat(invariant("duplicate_payouts")).isEqualTo(before + 1);
    }

    @Test
    void withoutADeadLetterQueueAFailingCommandIsRetriedInPlace() {
        breakpoints.set(Case02Lab.NO_DLQ, "on");
        when(bank.requestPayout(any(), anyString()))
                .thenThrow(new BankUnavailableException("down", null))
                .thenReturn(BankPayoutResult.paid("BANK-3"));
        PayoutRequestedEvent command = waitingSaga();

        assertThat(handler.handle(command)).isTrue();

        verify(bank, times(2)).requestPayout(any(), anyString());
        assertThat(state(command)).isEqualTo(ExternalTransfer.State.COMPLETED);
    }

    /** A saga in PAYOUT_REQUESTED and the command the orchestrator sent for it. */
    private PayoutRequestedEvent waitingSaga() {
        UUID owner = UUID.randomUUID();
        Account account = new Account(uniqueAccountNumber(), "USD", owner);
        account.deposit(new BigDecimal("100.00"));
        UUID accountId = accountRepository.saveAndFlush(account).getId();
        ExternalTransfer started = service.start(owner, accountId, new BigDecimal("10.00"), "OTHER", "AR-1",
                "c2-" + UUID.randomUUID());
        while (orchestrator.runOneStep()) {
            // until no step is due
        }
        String payload = jdbc.queryForObject("""
                SELECT payload FROM outbox_events WHERE aggregate_id = ? AND event_type = 'PAYOUT_REQUESTED'
                """, String.class, started.getId());
        return objectMapper.readValue(payload, PayoutRequestedEvent.class);
    }

    private ExternalTransfer.State state(PayoutRequestedEvent command) {
        return transfers.findById(command.externalTransferId()).orElseThrow().getState();
    }

    private double invariant(String name) {
        return invariants.check().stream()
                .filter(r -> r.invariant().name().equals(name))
                .findFirst().orElseThrow().value();
    }
}
