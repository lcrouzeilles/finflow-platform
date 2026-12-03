package com.finflow.transaction_service.lab.case03;

import com.finflow.transaction_service.AbstractIntegrationTest;
import com.finflow.transaction_service.domain.account.Account;
import com.finflow.transaction_service.lab.LabBreakpoints;
import com.finflow.transaction_service.lab.LabInvariantChecker;
import com.finflow.transaction_service.payout.BankPayoutResult;
import com.finflow.transaction_service.payout.ExternalTransfer;
import com.finflow.transaction_service.payout.ExternalTransferRepository;
import com.finflow.transaction_service.payout.ExternalTransferService;
import com.finflow.transaction_service.payout.SagaOrchestrator;
import com.finflow.transaction_service.repository.AccountRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.util.UUID;

import static com.finflow.transaction_service.support.Concurrency.uniqueAccountNumber;
import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = {
        "finflow.lab.refresh-interval-ms=3600000",
        "finflow.lab.invariant-interval-ms=3600000",
        "finflow.saga.poll-interval-ms=3600000"
})
@ActiveProfiles({"test", "lab"})
class Case03LabIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private LabBreakpoints breakpoints;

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

    @AfterEach
    void reset() {
        breakpoints.reset();
    }

    @Test
    void withoutCompensationTheDebitNeverComesBack() {
        breakpoints.set(Case03Lab.NO_COMPENSATION, "on");
        double before = invariant("unrefunded_failures");

        Rejected rejected = rejectedSaga();
        runSteps();

        assertThat(transfers.findById(rejected.id()).orElseThrow().getState()).isEqualTo(ExternalTransfer.State.FAILED);
        assertThat(balance(rejected.account())).isEqualByComparingTo("60.00");
        assertThat(invariant("unrefunded_failures")).isEqualTo(before + 1);
    }

    @Test
    void aRetriedNonAtomicCompensationRefundsTwice() {
        breakpoints.set(Case03Lab.NOT_IDEMPOTENT, "on");
        breakpoints.set(Case03Lab.CRASH_AFTER_REFUND, "on");
        double before = invariant("double_refunds");

        Rejected rejected = rejectedSaga();
        runStepsIncludingRetries(rejected.id());

        assertThat(balance(rejected.account())).isEqualByComparingTo("140.00");
        assertThat(invariant("double_refunds")).isEqualTo(before + 1);
    }

    @Test
    void anAtomicCompensationSurvivesTheSameCrash() {
        breakpoints.set(Case03Lab.CRASH_AFTER_REFUND, "on");
        double before = invariant("double_refunds");

        Rejected rejected = rejectedSaga();
        runStepsIncludingRetries(rejected.id());

        assertThat(transfers.findById(rejected.id()).orElseThrow().getState()).isEqualTo(ExternalTransfer.State.FAILED);
        assertThat(balance(rejected.account())).isEqualByComparingTo("100.00");
        assertThat(invariant("double_refunds")).isEqualTo(before);
    }

    private record Rejected(UUID id, UUID account) {
    }

    /** A saga whose payout the bank rejected: COMPENSATING, waiting for the orchestrator. */
    private Rejected rejectedSaga() {
        UUID owner = UUID.randomUUID();
        Account account = new Account(uniqueAccountNumber(), "USD", owner);
        account.deposit(new BigDecimal("100.00"));
        UUID accountId = accountRepository.saveAndFlush(account).getId();
        ExternalTransfer started = service.start(owner, accountId, new BigDecimal("40.00"), "OTHER", "REJECT-1",
                "c3-" + UUID.randomUUID());
        runSteps();
        service.payoutResult(started.getId(), BankPayoutResult.rejected("no such account"));
        return new Rejected(started.getId(), accountId);
    }

    private void runSteps() {
        while (orchestrator.runOneStep()) {
            // until no step is due
        }
    }

    /** Runs steps, making a failed step due again at once instead of waiting its backoff. */
    private void runStepsIncludingRetries(UUID id) {
        for (int i = 0; i < 5; i++) {
            runSteps();
            if (transfers.findById(id).orElseThrow().isTerminal()) {
                return;
            }
            jdbc.update("UPDATE external_transfers SET next_attempt_at = now() WHERE id = ?", id);
        }
    }

    private BigDecimal balance(UUID account) {
        return accountRepository.findById(account).orElseThrow().getBalance();
    }

    private double invariant(String name) {
        return invariants.check().stream()
                .filter(r -> r.invariant().name().equals(name))
                .findFirst().orElseThrow().value();
    }
}
