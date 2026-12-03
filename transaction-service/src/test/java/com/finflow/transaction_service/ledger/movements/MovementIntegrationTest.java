package com.finflow.transaction_service.ledger.movements;

import com.finflow.transaction_service.AbstractIntegrationTest;
import com.finflow.transaction_service.domain.account.Account;
import com.finflow.transaction_service.exception.AccountNotFoundException;
import com.finflow.transaction_service.ledger.Journal;
import com.finflow.transaction_service.ledger.LedgerService;
import com.finflow.transaction_service.ledger.SystemAccount;
import com.finflow.transaction_service.repository.AccountRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;

import static com.finflow.transaction_service.support.Concurrency.uniqueAccountNumber;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
class MovementIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private MovementService movements;

    @Autowired
    private LedgerService ledgerService;

    @Autowired
    private AccountRepository accountRepository;

    @Test
    void cursorPagesWalkEveryMovementNewestFirstExactlyOnce() {
        UUID owner = UUID.randomUUID();
        UUID account = accountWithMovements(owner, 45);

        List<MovementPage.Movement> seen = new ArrayList<>();
        String cursor = null;
        int pages = 0;
        do {
            MovementPage page = movements.page(account, owner, 10, cursor);
            seen.addAll(page.items());
            cursor = page.nextCursor();
            pages++;
        } while (cursor != null);

        assertThat(pages).isEqualTo(5);
        assertThat(seen).hasSize(45);
        assertThat(new HashSet<>(seen.stream().map(MovementPage.Movement::entryId).toList())).hasSize(45);
        for (int i = 1; i < seen.size(); i++) {
            assertThat(seen.get(i).createdAt()).isBeforeOrEqualTo(seen.get(i - 1).createdAt());
        }
        assertThat(seen.getFirst().counterpart()).isEqualTo(SystemAccount.STRIPE_CLEARING.name());
    }

    @Test
    void onlyTheOwnerCanListAndLimitsAreBounded() {
        UUID owner = UUID.randomUUID();
        UUID account = accountWithMovements(owner, 3);

        assertThatThrownBy(() -> movements.page(account, UUID.randomUUID(), null, null))
                .isInstanceOf(AccountNotFoundException.class);
        assertThatThrownBy(() -> movements.page(account, owner, 0, null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> movements.page(account, owner, 10, "not-a-cursor"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(movements.page(account, owner, null, null).items()).hasSize(3);
    }

    private UUID accountWithMovements(UUID owner, int count) {
        Account account = new Account(uniqueAccountNumber(), "USD", owner);
        account.deposit(new BigDecimal(count));
        UUID id = accountRepository.saveAndFlush(account).getId();
        for (int i = 0; i < count; i++) {
            ledgerService.post(Journal.inbound(UUID.randomUUID(), SystemAccount.STRIPE_CLEARING, id,
                    BigDecimal.ONE, "USD"));
        }
        return id;
    }
}
