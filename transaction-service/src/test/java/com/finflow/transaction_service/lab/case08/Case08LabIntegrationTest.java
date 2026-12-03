package com.finflow.transaction_service.lab.case08;

import com.finflow.transaction_service.AbstractIntegrationTest;
import com.finflow.transaction_service.domain.account.Account;
import com.finflow.transaction_service.lab.LabBreakpoints;
import com.finflow.transaction_service.lab.LabInvariantChecker;
import com.finflow.transaction_service.payout.BankPayoutResult;
import com.finflow.transaction_service.payout.ExternalTransfer;
import com.finflow.transaction_service.payout.ExternalTransferRepository;
import com.finflow.transaction_service.payout.ExternalTransferService;
import com.finflow.transaction_service.payout.SagaOrchestrator;
import com.finflow.transaction_service.payout.webhook.BankWebhookService;
import com.finflow.transaction_service.repository.AccountRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.util.UUID;

import static com.finflow.transaction_service.support.Concurrency.uniqueAccountNumber;
import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = {
        "finflow.lab.refresh-interval-ms=3600000",
        "finflow.lab.invariant-interval-ms=3600000",
        "finflow.saga.poll-interval-ms=3600000",
        "finflow.bank.webhook-secret=bank_whsec_test_only"
})
@ActiveProfiles({"test", "lab"})
class Case08LabIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private LabBreakpoints breakpoints;

    @Autowired
    private BankWebhookService webhooks;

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

    @AfterEach
    void reset() {
        breakpoints.reset();
    }

    @Test
    void aTrustingEndpointAcceptsForgeriesAndRewindsSagas() {
        breakpoints.set(Case08Lab.NO_SIGNATURE, "on");
        breakpoints.set(Case08Lab.LAST_WRITE_WINS, "on");
        double forgedBefore = invariant("forged_webhooks_accepted");
        double regressionsBefore = invariant("status_regressions");
        UUID payout = completedPayout();

        BankWebhookService.Outcome outcome = webhooks.receive(body("payout.returned", payout), "t=0,v1=00");

        assertThat(outcome).isEqualTo(BankWebhookService.Outcome.APPLIED);
        assertThat(transfers.findById(payout).orElseThrow().getState()).isEqualTo(ExternalTransfer.State.COMPENSATING);
        assertThat(invariant("forged_webhooks_accepted")).isEqualTo(forgedBefore + 1);
        assertThat(invariant("status_regressions")).isEqualTo(regressionsBefore + 1);
    }

    @Test
    void withoutAnInboxARedeliveryIsAppliedAgain() {
        breakpoints.set(Case08Lab.NO_SIGNATURE, "on");
        breakpoints.set(Case08Lab.NO_INBOX, "on");
        UUID payout = completedPayout();
        String body = body("payout.returned", payout);

        webhooks.receive(body, null);
        BankWebhookService.Outcome again = webhooks.receive(body, null);

        assertThat(again).isNotEqualTo(BankWebhookService.Outcome.DUPLICATE);
    }

    private static String body(String type, UUID payout) {
        return "{\"eventId\":\"evt-" + UUID.randomUUID().toString().substring(0, 8) + "-fixed\",\"type\":\"" + type
                + "\",\"payoutId\":\"" + payout + "\"}";
    }

    private UUID completedPayout() {
        UUID owner = UUID.randomUUID();
        Account account = new Account(uniqueAccountNumber(), "USD", owner);
        account.deposit(new BigDecimal("100.00"));
        UUID accountId = accountRepository.saveAndFlush(account).getId();
        ExternalTransfer started = service.start(owner, accountId, new BigDecimal("10.00"), "OTHER", "AR-1",
                "c8-" + UUID.randomUUID());
        while (orchestrator.runOneStep()) {
            // until no step is due
        }
        service.payoutResult(started.getId(), BankPayoutResult.paid("BANK-1"));
        return started.getId();
    }

    private double invariant(String name) {
        return invariants.check().stream()
                .filter(r -> r.invariant().name().equals(name))
                .findFirst().orElseThrow().value();
    }
}
