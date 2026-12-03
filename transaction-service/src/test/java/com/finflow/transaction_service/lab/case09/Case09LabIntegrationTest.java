package com.finflow.transaction_service.lab.case09;

import com.finflow.transaction_service.AbstractIntegrationTest;
import com.finflow.transaction_service.domain.account.Account;
import com.finflow.transaction_service.lab.LabBreakpoints;
import com.finflow.transaction_service.ledger.movements.MovementPage;
import com.finflow.transaction_service.ledger.movements.MovementService;
import com.finflow.transaction_service.repository.AccountRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static com.finflow.transaction_service.support.Concurrency.uniqueAccountNumber;
import static org.assertj.core.api.Assertions.assertThat;

/** The broken variants are slow, not wrong: every mode returns the same movements. */
@SpringBootTest(properties = {
        "finflow.lab.refresh-interval-ms=3600000",
        "finflow.lab.invariant-interval-ms=3600000"
})
@ActiveProfiles({"test", "lab"})
class Case09LabIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private LabBreakpoints breakpoints;

    @Autowired
    private MovementService movements;

    @Autowired
    private LabMovementsController lab;

    @Autowired
    private AccountRepository accountRepository;

    @Autowired
    private JdbcTemplate jdbc;

    @AfterEach
    void reset() {
        breakpoints.reset();
        lab.syncIndex();
    }

    @Test
    void offsetAndNPlusOneReturnTheSameMovementsAsKeyset() {
        UUID owner = UUID.randomUUID();
        UUID account = accountRepository.saveAndFlush(new Account(uniqueAccountNumber(), "USD", owner)).getId();
        lab.seed(new LabMovementsController.SeedRequest(account, 30));

        List<UUID> keyset = walk(account, owner);
        breakpoints.set(Case09Lab.PAGINATION, "offset");
        breakpoints.set(Case09Lab.N_PLUS_1, "on");
        breakpoints.set(Case09Lab.CACHE_OFF, "on");
        List<UUID> broken = walk(account, owner);

        assertThat(keyset).hasSize(30).isEqualTo(broken);
    }

    @Test
    void theIndexFollowsTheBreakpoint() {
        breakpoints.set(Case09Lab.INDEX_DROPPED, "on");
        lab.syncIndex();
        assertThat(indexExists()).isFalse();

        breakpoints.set(Case09Lab.INDEX_DROPPED, "off");
        lab.syncIndex();
        assertThat(indexExists()).isTrue();
    }

    private List<UUID> walk(UUID account, UUID owner) {
        List<UUID> ids = new ArrayList<>();
        String cursor = null;
        do {
            MovementPage page = movements.page(account, owner, 7, cursor);
            page.items().forEach(m -> ids.add(m.entryId()));
            cursor = page.nextCursor();
        } while (cursor != null);
        return ids;
    }

    private boolean indexExists() {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM pg_indexes WHERE indexname = ?)", Boolean.class,
                LabMovementsController.INDEX));
    }
}
