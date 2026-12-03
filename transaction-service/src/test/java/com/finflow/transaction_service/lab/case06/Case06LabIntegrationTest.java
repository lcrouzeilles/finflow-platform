package com.finflow.transaction_service.lab.case06;

import com.finflow.transaction_service.AbstractIntegrationTest;
import com.finflow.transaction_service.domain.account.Account;
import com.finflow.transaction_service.domain.transaction.TransferRequest;
import com.finflow.transaction_service.lab.LabBreakpoints;
import com.finflow.transaction_service.ledger.AdjustmentService;
import com.finflow.transaction_service.ledger.LedgerReconciliationJob;
import com.finflow.transaction_service.ledger.LedgerService;
import com.finflow.transaction_service.repository.AccountRepository;
import com.finflow.transaction_service.service.TransferService;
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
        "finflow.lab.invariant-interval-ms=3600000"
})
@ActiveProfiles({"test", "lab"})
class Case06LabIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private LabBreakpoints breakpoints;

    @Autowired
    private TransferService transferService;

    @Autowired
    private AdjustmentService adjustmentService;

    @Autowired
    private LedgerService ledgerService;

    @Autowired
    private LedgerReconciliationJob reconciliation;

    @Autowired
    private AccountRepository accountRepository;

    @Autowired
    private JdbcTemplate jdbc;

    @AfterEach
    void reset() {
        breakpoints.reset();
    }

    @Test
    void movingMoneyWithoutEntriesLeavesBalancesNobodyCanExplain() {
        breakpoints.set(Case06Lab.SKIP_ENTRIES, "on");
        UUID owner = UUID.randomUUID();
        UUID source = account(owner, "100.00");
        UUID destination = account(owner, "0.00");
        BigDecimal ledgerBefore = ledgerService.ledgerBalance(destination);

        transferService.transfer(new TransferRequest(source, destination, BigDecimal.TEN,
                "c6-" + UUID.randomUUID()), owner);

        assertThat(accountRepository.findById(destination).orElseThrow().getBalance()).isEqualByComparingTo("10");
        assertThat(ledgerService.ledgerBalance(destination)).isEqualByComparingTo(ledgerBefore);
        reconciliation.reconcile();
        assertThat(isDiscrepant(destination)).isTrue();
    }

    @Test
    void aDirectUpdateCorrectionIsNotAJournal() {
        breakpoints.set(Case06Lab.DIRECT_ADJUST, "on");
        UUID account = account(UUID.randomUUID(), "0.00");

        AdjustmentService.Adjustment adjustment =
                adjustmentService.adjust(account, new BigDecimal("25.00"), "goodwill", "ops-1");

        assertThat(adjustment.journalId()).isNull();
        assertThat(adjustment.balance()).isEqualByComparingTo("25.00");
        assertThat(ledgerService.ledgerBalance(account)).isEqualByComparingTo("0");
        reconciliation.reconcile();
        assertThat(isDiscrepant(account)).isTrue();
    }

    @Test
    void theProductionCorrectionKeepsTheLedgerInAgreement() {
        UUID account = account(UUID.randomUUID(), "0.00");

        adjustmentService.adjust(account, new BigDecimal("25.00"), "goodwill", "ops-1");

        reconciliation.reconcile();
        assertThat(isDiscrepant(account)).isFalse();
    }

    private boolean isDiscrepant(UUID account) {
        return jdbc.queryForObject("SELECT count(*) FROM ledger_discrepancies WHERE account_id = ?",
                Integer.class, account) > 0;
    }

    private UUID account(UUID owner, String balance) {
        Account account = new Account(uniqueAccountNumber(), "USD", owner);
        if (new BigDecimal(balance).signum() > 0) {
            account.deposit(new BigDecimal(balance));
        }
        return accountRepository.saveAndFlush(account).getId();
    }
}
