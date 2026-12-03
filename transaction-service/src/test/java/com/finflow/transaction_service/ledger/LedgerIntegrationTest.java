package com.finflow.transaction_service.ledger;

import com.finflow.transaction_service.AbstractIntegrationTest;
import com.finflow.transaction_service.domain.account.Account;
import com.finflow.transaction_service.domain.transaction.TransferRequest;
import com.finflow.transaction_service.exception.InsufficientFundsException;
import com.finflow.transaction_service.repository.AccountRepository;
import com.finflow.transaction_service.service.TransferService;
import com.finflow.transaction_service.service.withdrawal.WithdrawalService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.PlatformTransactionManager;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.finflow.transaction_service.support.Concurrency.uniqueAccountNumber;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
class LedgerIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private LedgerService ledgerService;

    @Autowired
    private AdjustmentService adjustmentService;

    @Autowired
    private LedgerReconciliationJob reconciliation;

    @Autowired
    private TransferService transferService;

    @Autowired
    private WithdrawalService withdrawalService;

    @Autowired
    private AccountRepository accountRepository;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Test
    void shouldRefuseAnUnbalancedJournal() {
        UUID account = funded(UUID.randomUUID(), "0.00");
        Journal unbalanced = new Journal(UUID.randomUUID(), "USD", List.of(
                new Journal.Entry(account, null, Journal.Direction.CREDIT, new BigDecimal("10")),
                new Journal.Entry(null, SystemAccount.STRIPE_CLEARING, Journal.Direction.DEBIT, new BigDecimal("9"))));

        assertThatThrownBy(() -> ledgerService.post(unbalanced))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("do not equal");
    }

    @Test
    void transfersAndWithdrawalsPostBalancedJournals() {
        UUID owner = UUID.randomUUID();
        UUID source = funded(owner, "100.00");
        UUID destination = funded(owner, "0.00");

        transferService.transfer(new TransferRequest(source, destination, new BigDecimal("30.00"),
                "ledger-" + UUID.randomUUID()), owner);
        withdrawalService.withdraw(source, owner, new BigDecimal("20.00"), "ledger-" + UUID.randomUUID());

        assertThat(ledgerService.ledgerBalance(source)).isEqualByComparingTo("50.00");
        assertThat(ledgerService.ledgerBalance(destination)).isEqualByComparingTo("30.00");
        assertThat(accountRepository.findById(source).orElseThrow().getBalance()).isEqualByComparingTo("50.00");
        assertThat(unbalancedJournals()).isZero();
    }

    @Test
    void anAdjustmentIsAJournalWithItsReasonAndAuthor() {
        UUID account = funded(UUID.randomUUID(), "100.00");

        AdjustmentService.Adjustment adjustment =
                adjustmentService.adjust(account, new BigDecimal("-15.00"), "duplicate fee refund", "ops-1");

        assertThat(adjustment.balance()).isEqualByComparingTo("85.00");
        assertThat(ledgerService.ledgerBalance(account)).isEqualByComparingTo("85.00");
        Map<String, Object> audit = jdbc.queryForMap(
                "SELECT reason, operator FROM ledger_adjustments WHERE journal_id = ?", adjustment.journalId());
        assertThat(audit).containsEntry("reason", "duplicate fee refund").containsEntry("operator", "ops-1");
        assertThatThrownBy(() -> adjustmentService.adjust(account, new BigDecimal("-1000"), "too much", "ops-1"))
                .isInstanceOf(InsufficientFundsException.class);
    }

    @Test
    void reconciliationReportsAndResolvesDiscrepancies() {
        UUID account = funded(UUID.randomUUID(), "100.00");
        reconciliation.reconcile();
        assertThat(discrepancy(account)).isNull();

        jdbc.update("UPDATE accounts SET balance = balance + 50 WHERE id = ?", account);
        reconciliation.reconcile();
        assertThat(discrepancy(account)).isEqualByComparingTo("50.00");

        jdbc.update("UPDATE accounts SET balance = balance - 50 WHERE id = ?", account);
        reconciliation.reconcile();
        assertThat(discrepancy(account)).isNull();
    }

    /** An account whose balance comes from a deposit journal, as production money does. */
    private UUID funded(UUID owner, String amount) {
        Account saved = accountRepository.saveAndFlush(new Account(uniqueAccountNumber(), "USD", owner));
        BigDecimal value = new BigDecimal(amount);
        if (value.signum() > 0) {
            new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
                Account account = accountRepository.findByIdForUpdate(saved.getId()).orElseThrow();
                account.deposit(value);
                accountRepository.save(account);
                ledgerService.post(Journal.inbound(UUID.randomUUID(), SystemAccount.STRIPE_CLEARING,
                        saved.getId(), value, "USD"));
            });
        }
        return saved.getId();
    }

    private BigDecimal discrepancy(UUID account) {
        List<BigDecimal> rows = jdbc.queryForList(
                "SELECT difference FROM ledger_discrepancies WHERE account_id = ?", BigDecimal.class, account);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    private long unbalancedJournals() {
        return jdbc.queryForObject("""
                SELECT count(*) FROM (SELECT journal_id FROM journal_entries GROUP BY journal_id
                HAVING sum(CASE direction WHEN 'DEBIT' THEN amount ELSE -amount END) <> 0) j
                """, Long.class);
    }
}
