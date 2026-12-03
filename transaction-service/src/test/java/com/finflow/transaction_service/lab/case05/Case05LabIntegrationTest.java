package com.finflow.transaction_service.lab.case05;

import com.finflow.transaction_service.AbstractIntegrationTest;
import com.finflow.transaction_service.domain.account.Account;
import com.finflow.transaction_service.domain.transaction.TransferRequest;
import com.finflow.transaction_service.exception.InsufficientFundsException;
import com.finflow.transaction_service.lab.LabBreakpoints;
import com.finflow.transaction_service.lab.LabInvariantChecker;
import com.finflow.transaction_service.repository.AccountRepository;
import com.finflow.transaction_service.service.TransferService;
import com.finflow.transaction_service.service.withdrawal.WithdrawalService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static com.finflow.transaction_service.support.Concurrency.concurrently;
import static com.finflow.transaction_service.support.Concurrency.uniqueAccountNumber;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Case 5 in the lab: the broken variants really break, and production
 * behaviour (every breakpoint off) does not.
 */
@SpringBootTest(properties = {
        "finflow.lab.refresh-interval-ms=3600000",
        "finflow.lab.invariant-interval-ms=3600000"
})
@ActiveProfiles({"test", "lab"})
class Case05LabIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private LabBreakpoints breakpoints;

    @Autowired
    private WithdrawalService withdrawalService;

    @Autowired
    private TransferService transferService;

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
    void withoutLocksConcurrentWithdrawalsSpendTheSameMoney() throws Exception {
        breakpoints.set(Case05Lab.LOCK_STRATEGY, "none");
        breakpoints.set(Case05Lab.RACE_DELAY, "300");
        UUID owner = UUID.randomUUID();
        UUID accountId = account(owner, "100.00");

        List<Throwable> results = concurrently(4, () ->
                withdrawalService.withdraw(accountId, owner, new BigDecimal("80.00"), "c5-" + UUID.randomUUID()));

        long approved = results.stream().filter(r -> r == null).count();
        assertThat(approved).as("withdrawals approved against the same balance").isGreaterThan(1);
        BigDecimal explained = new BigDecimal("100.00")
                .subtract(new BigDecimal("80.00").multiply(BigDecimal.valueOf(approved)));
        assertThat(accountRepository.findById(accountId).orElseThrow().getBalance())
                .as("the balance no longer matches the recorded withdrawals")
                .isNotEqualByComparingTo(explained);
    }

    @Test
    void theProductionLockKeepsConcurrentWithdrawalsCorrect() throws Exception {
        breakpoints.set(Case05Lab.RACE_DELAY, "300");
        UUID owner = UUID.randomUUID();
        UUID accountId = account(owner, "100.00");

        List<Throwable> results = concurrently(4, () ->
                withdrawalService.withdraw(accountId, owner, new BigDecimal("80.00"), "c5-" + UUID.randomUUID()));

        assertThat(results.stream().filter(r -> r == null).count()).isEqualTo(1);
        assertThat(results).filteredOn(r -> r != null).allMatch(r -> r instanceof InsufficientFundsException);
        assertThat(accountRepository.findById(accountId).orElseThrow().getBalance()).isEqualByComparingTo("20.00");
    }

    @Test
    void unorderedLocksDeadlockOppositeTransfers() throws Exception {
        breakpoints.set(Case05Lab.UNORDERED_LOCKS, "on");
        breakpoints.set(Case05Lab.RACE_DELAY, "500");
        UUID owner = UUID.randomUUID();
        UUID a = account(owner, "100.00");
        UUID b = account(owner, "100.00");

        List<Throwable> results = opposite(owner, a, b);

        assertThat(results).anyMatch(r -> r instanceof PessimisticLockingFailureException);
    }

    @Test
    void orderedLocksNeverDeadlock() throws Exception {
        breakpoints.set(Case05Lab.RACE_DELAY, "500");
        UUID owner = UUID.randomUUID();
        UUID a = account(owner, "100.00");
        UUID b = account(owner, "100.00");

        List<Throwable> results = opposite(owner, a, b);

        assertThat(results).containsOnlyNulls();
        assertThat(accountRepository.findById(a).orElseThrow().getBalance()).isEqualByComparingTo("100.00");
    }

    @Test
    void negativeBalancesAreMeasured() {
        UUID accountId = account(UUID.randomUUID(), "0.00");
        double before = value("negative_balances");

        jdbc.update("UPDATE accounts SET balance = -1 WHERE id = ?", accountId);

        assertThat(value("negative_balances")).isEqualTo(before + 1);
        jdbc.update("UPDATE accounts SET balance = 0 WHERE id = ?", accountId);
    }

    /** A to B and B to A at the same moment; null marks a success. */
    private List<Throwable> opposite(UUID owner, UUID a, UUID b) throws Exception {
        return concurrently(List.of(
                () -> transfer(owner, a, b),
                () -> transfer(owner, b, a)));
    }

    private void transfer(UUID owner, UUID from, UUID to) {
        transferService.transfer(new TransferRequest(from, to, new BigDecimal("10.00"),
                "c5-dl-" + UUID.randomUUID()), owner);
    }

    private double value(String name) {
        return invariants.check().stream()
                .filter(r -> r.invariant().name().equals(name))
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
