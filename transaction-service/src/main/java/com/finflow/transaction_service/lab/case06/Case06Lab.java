package com.finflow.transaction_service.lab.case06;

import com.finflow.transaction_service.lab.LabBreakpoint;
import com.finflow.transaction_service.lab.LabBreakpoints;
import com.finflow.transaction_service.lab.LabInvariant;
import com.finflow.transaction_service.lab.LabOnly;
import com.finflow.transaction_service.lab.LabPreset;
import com.finflow.transaction_service.ledger.AdjustmentService;
import com.finflow.transaction_service.ledger.Journal;
import com.finflow.transaction_service.ledger.LedgerService;
import com.finflow.transaction_service.repository.AccountRepository;
import io.micrometer.tracing.Tracer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.cache.CacheManager;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.Map;

/**
 * Case 6 (ledger and reconciliation): a balance nobody can explain.
 *
 * <ul>
 *   <li>{@code ledger.skip-entries}: money moves but no journal is written,
 *       as in a system that only keeps a mutable balance.</li>
 *   <li>{@code ledger.admin-direct-adjust}: an operator's correction is an
 *       UPDATE of the balance instead of a journal.</li>
 * </ul>
 * Either way the reconciliation job (production) finds the accounts whose
 * balance no longer matches their entries.
 */
@LabOnly
@Configuration
public class Case06Lab {

    static final String SKIP_ENTRIES = "ledger.skip-entries";
    static final String DIRECT_ADJUST = "ledger.admin-direct-adjust";

    private static final Logger log = LoggerFactory.getLogger(Case06Lab.class);

    @Bean
    LabBreakpoint skipEntries() {
        return LabBreakpoint.toggle(SKIP_ENTRIES, 6,
                "Mueve la plata sin escribir asientos: solo cambia el saldo, sin historial que lo explique.");
    }

    @Bean
    LabBreakpoint directAdjust() {
        return LabBreakpoint.toggle(DIRECT_ADJUST, 6,
                "Las correcciones manuales hacen UPDATE del saldo en vez de registrar un asiento de ajuste.");
    }

    @Bean
    LabPreset case6MutableBalance() {
        return new LabPreset("case-6-mutable-balance",
                "Saldo mutable sin asientos y correcciones con UPDATE directo",
                Map.of(SKIP_ENTRIES, "on", DIRECT_ADJUST, "on"));
    }

    @Bean
    LabInvariant ledgerDiscrepancies() {
        return LabInvariant.sql("ledger_discrepancies", 6,
                "Cuentas cuyo saldo no coincide con el ledger según la última conciliación",
                "SELECT count(*) FROM ledger_discrepancies");
    }

    @Bean
    LabInvariant unbalancedJournals() {
        return LabInvariant.sql("unbalanced_journals", 6, "Asientos cuyos débitos no igualan sus créditos", """
                SELECT count(*) FROM (
                    SELECT journal_id FROM journal_entries GROUP BY journal_id
                    HAVING sum(CASE direction WHEN 'DEBIT' THEN amount ELSE -amount END) <> 0
                ) j
                """);
    }

    @Bean
    @Primary
    LedgerService labLedgerService(JdbcTemplate jdbc, LabBreakpoints breakpoints, ObjectProvider<Tracer> tracer) {
        return new LedgerService(jdbc, tracer) {
            @Override
            public void post(Journal journal) {
                if (breakpoints.isOn(SKIP_ENTRIES)) {
                    // BROKEN: the balance changes, the ledger does not.
                    log.warn("LAB: journal {} not written (ledger.skip-entries)", journal.id());
                    return;
                }
                super.post(journal);
            }
        };
    }

    @Bean
    @Primary
    AdjustmentService labAdjustmentService(
            AccountRepository accountRepository,
            LedgerService ledgerService,
            JdbcTemplate jdbc,
            ApplicationEventPublisher eventPublisher,
            LabBreakpoints breakpoints,
            CacheManager cacheManager
    ) {
        return new LabAdjustmentService(accountRepository, ledgerService, jdbc, eventPublisher,
                breakpoints, cacheManager);
    }
}
