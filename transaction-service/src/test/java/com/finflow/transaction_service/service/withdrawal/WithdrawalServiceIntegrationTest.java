package com.finflow.transaction_service.service.withdrawal;

import com.finflow.transaction_service.AbstractIntegrationTest;
import com.finflow.transaction_service.domain.account.Account;
import com.finflow.transaction_service.exception.AccountNotFoundException;
import com.finflow.transaction_service.exception.IdempotencyKeyConflictException;
import com.finflow.transaction_service.exception.InsufficientFundsException;
import com.finflow.transaction_service.ledger.LedgerService;
import com.finflow.transaction_service.repository.AccountRepository;
import com.finflow.transaction_service.repository.TransactionRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static com.finflow.transaction_service.support.Concurrency.concurrently;
import static com.finflow.transaction_service.support.Concurrency.uniqueAccountNumber;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Withdrawals against a real PostgreSQL. Every correct strategy (the
 * production pessimistic lock and the two alternatives the lab can select)
 * lets exactly one of several concurrent withdrawals spend the same money.
 */
@SpringBootTest
@ActiveProfiles("test")
class WithdrawalServiceIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private WithdrawalService withdrawalService;

    @Autowired
    private AccountRepository accountRepository;

    @Autowired
    private TransactionRepository transactionRepository;

    @Autowired
    private PessimisticBalanceWithdrawal pessimistic;

    @Autowired
    private ApplicationEventPublisher eventPublisher;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private LedgerService ledgerService;

    @Test
    void shouldDebitAndRecordTheWithdrawal() {
        UUID owner = UUID.randomUUID();
        UUID accountId = account(owner, "100.00");

        Withdrawal withdrawal = withdrawalService.withdraw(accountId, owner, new BigDecimal("30.00"), key());

        assertThat(withdrawal.balance()).isEqualByComparingTo("70.00");
        assertThat(accountRepository.findById(accountId).orElseThrow().getBalance()).isEqualByComparingTo("70.00");
        assertThat(transactionRepository.findById(withdrawal.transactionId())).isPresent();
    }

    @Test
    void shouldReplayTheSameKeyWithoutDebitingTwice() {
        UUID owner = UUID.randomUUID();
        UUID accountId = account(owner, "100.00");
        String key = key();

        Withdrawal first = withdrawalService.withdraw(accountId, owner, new BigDecimal("30.00"), key);
        Withdrawal again = withdrawalService.withdraw(accountId, owner, new BigDecimal("30.00"), key);

        assertThat(again.transactionId()).isEqualTo(first.transactionId());
        assertThat(accountRepository.findById(accountId).orElseThrow().getBalance()).isEqualByComparingTo("70.00");
        assertThatThrownBy(() -> withdrawalService.withdraw(accountId, owner, new BigDecimal("31.00"), key))
                .isInstanceOf(IdempotencyKeyConflictException.class);
    }

    @Test
    void shouldHideAccountsOfOtherOwnersAndRejectOverdrafts() {
        UUID owner = UUID.randomUUID();
        UUID accountId = account(owner, "10.00");

        assertThatThrownBy(() -> withdrawalService.withdraw(accountId, UUID.randomUUID(), BigDecimal.ONE, key()))
                .isInstanceOf(AccountNotFoundException.class);
        assertThatThrownBy(() -> withdrawalService.withdraw(accountId, owner, new BigDecimal("10.01"), key()))
                .isInstanceOf(InsufficientFundsException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"pessimistic", "conditional", "optimistic"})
    void concurrentWithdrawalsMustNotSpendTheSameMoneyTwice(String strategy) throws Exception {
        BalanceWithdrawal balanceWithdrawal = switch (strategy) {
            case "conditional" -> new ConditionalUpdateBalanceWithdrawal(accountRepository);
            case "optimistic" -> new OptimisticBalanceWithdrawal(accountRepository);
            default -> pessimistic;
        };
        WithdrawalService service = new WithdrawalService(balanceWithdrawal, accountRepository,
                transactionRepository, eventPublisher, ledgerService, transactionManager);

        UUID owner = UUID.randomUUID();
        UUID accountId = account(owner, "100.00");

        List<Throwable> failures = concurrently(8, () ->
                service.withdraw(accountId, owner, new BigDecimal("80.00"), key()));

        long succeeded = failures.stream().filter(f -> f == null).count();
        assertThat(succeeded).isEqualTo(1);
        assertThat(failures).filteredOn(f -> f != null).allMatch(f -> f instanceof InsufficientFundsException);
        assertThat(accountRepository.findById(accountId).orElseThrow().getBalance()).isEqualByComparingTo("20.00");
    }

    private UUID account(UUID owner, String balance) {
        Account account = new Account(uniqueAccountNumber(), "USD", owner);
        account.deposit(new BigDecimal(balance));
        return accountRepository.saveAndFlush(account).getId();
    }

    private static String key() {
        return "withdrawal-test-" + UUID.randomUUID();
    }
}
