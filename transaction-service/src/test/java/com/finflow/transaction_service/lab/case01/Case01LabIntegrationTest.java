package com.finflow.transaction_service.lab.case01;

import com.finflow.transaction_service.AbstractIntegrationTest;
import com.finflow.transaction_service.domain.account.Account;
import com.finflow.transaction_service.domain.transaction.Transaction;
import com.finflow.transaction_service.domain.transaction.TransferRequest;
import com.finflow.transaction_service.event.TransferCompletedEvent;
import com.finflow.transaction_service.event.TransferEventProducer;
import com.finflow.transaction_service.lab.LabBreakpoint;
import com.finflow.transaction_service.lab.LabBreakpoints;
import com.finflow.transaction_service.lab.LabInvariantChecker;
import com.finflow.transaction_service.repository.AccountRepository;
import com.finflow.transaction_service.service.OutboxPublishGate;
import com.finflow.transaction_service.service.TransferService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.math.BigDecimal;
import java.util.UUID;

import static com.finflow.transaction_service.support.Concurrency.uniqueAccountNumber;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * Case 1 in the lab. Kafka is not running in tests, so the producer is a
 * mock: what matters is whether an outbox row exists and whether a direct
 * send was attempted.
 */
@SpringBootTest(properties = {
        "finflow.lab.refresh-interval-ms=3600000",
        "finflow.lab.invariant-interval-ms=3600000",
        "finflow.lab.lost-event-grace-seconds=0",
        "finflow.lab.crash-mode=throw"
})
@ActiveProfiles({"test", "lab"})
class Case01LabIntegrationTest extends AbstractIntegrationTest {

    @MockitoBean
    private TransferEventProducer producer;

    @Autowired
    private LabBreakpoints breakpoints;

    @Autowired
    private TransferService transferService;

    @Autowired
    private AccountRepository accountRepository;

    @Autowired
    private LabInvariantChecker invariants;

    @Autowired
    private OutboxPublishGate gate;

    @Autowired
    private JdbcTemplate jdbc;

    @AfterEach
    void reset() {
        breakpoints.reset();
    }

    @Test
    void theOutboxStoresTheEventWithTheTransfer() throws Exception {
        Transaction transfer = transfer();

        assertThat(outboxRows(transfer)).isEqualTo(1);
        verify(producer, never()).publishAndAwait(any(), any());
    }

    @Test
    void theDualWriteSendsAfterTheCommitWithoutAnOutboxRow() throws Exception {
        breakpoints.set(Case01Lab.OUTBOX_BYPASS, "on");

        Transaction transfer = transfer();

        assertThat(outboxRows(transfer)).isZero();
        verify(producer).publishAndAwait(
                argThat((TransferCompletedEvent e) -> e.transactionId().equals(transfer.getId())), any());
    }

    @Test
    void aCrashBetweenCommitAndPublishLosesTheEvent() throws Exception {
        breakpoints.set(Case01Lab.OUTBOX_BYPASS, "on");
        breakpoints.set(Case01Lab.CRASH_PCT, "100");
        double before = lostEvents();

        Transaction transfer = transfer();

        verify(producer, never()).publishAndAwait(any(), any());
        assertThat(outboxRows(transfer)).isZero();
        assertThat(lostEvents()).isEqualTo(before + 1);
    }

    @Test
    void anEventWaitingInTheOutboxIsDelayedNotLost() {
        breakpoints.set(Case01Lab.RELAY_PAUSED, "on");
        double before = lostEvents();

        transfer();

        assertThat(gate.isOpen()).isFalse();
        assertThat(lostEvents()).isEqualTo(before);
    }

    @Test
    void aCrashAfterCommitKeepsTheOutboxRowAndSwitchesItselfOff() {
        breakpoints.set(Case01Lab.CRASH_NEXT_COMMIT, "on");
        UUID owner = UUID.randomUUID();
        UUID source = account(owner, "100.00");
        UUID destination = account(owner, "0.00");
        String key = "c1-" + UUID.randomUUID();

        assertThatThrownBy(() -> transferService.transfer(
                new TransferRequest(source, destination, BigDecimal.TEN, key), owner))
                .isInstanceOf(LabCrash.SimulatedCrashException.class);

        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM outbox_events o JOIN transactions t ON t.id = o.aggregate_id
                 WHERE t.idempotency_key = ?
                """, Integer.class, key)).isEqualTo(1);
        assertThat(breakpoints.value(Case01Lab.CRASH_NEXT_COMMIT)).isEqualTo(LabBreakpoint.OFF);
    }

    private Transaction transfer() {
        UUID owner = UUID.randomUUID();
        UUID source = account(owner, "100.00");
        UUID destination = account(owner, "0.00");
        return transferService.transfer(
                new TransferRequest(source, destination, BigDecimal.TEN, "c1-" + UUID.randomUUID()), owner);
    }

    private int outboxRows(Transaction transfer) {
        return jdbc.queryForObject("SELECT count(*) FROM outbox_events WHERE aggregate_id = ?",
                Integer.class, transfer.getId());
    }

    private double lostEvents() {
        return invariants.check().stream()
                .filter(r -> r.invariant().name().equals("lost_events"))
                .findFirst().orElseThrow().value();
    }

    private UUID account(UUID owner, String balance) {
        Account account = new Account(uniqueAccountNumber(), "USD", owner);
        if (new BigDecimal(balance).signum() > 0) {
            account.deposit(new BigDecimal(balance));
        }
        return accountRepository.saveAndFlush(account).getId();
    }
}
