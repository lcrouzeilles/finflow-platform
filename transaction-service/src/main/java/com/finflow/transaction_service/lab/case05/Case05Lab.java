package com.finflow.transaction_service.lab.case05;

import com.finflow.transaction_service.lab.LabBreakpoint;
import com.finflow.transaction_service.lab.LabBreakpoints;
import com.finflow.transaction_service.lab.LabInvariant;
import com.finflow.transaction_service.lab.LabOnly;
import com.finflow.transaction_service.lab.LabPreset;
import com.finflow.transaction_service.repository.AccountRepository;
import com.finflow.transaction_service.service.withdrawal.BalanceWithdrawal;
import com.finflow.transaction_service.service.withdrawal.PessimisticBalanceWithdrawal;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.Map;

/**
 * Case 5 (concurrency and locking): two withdrawals at the same time, and
 * two transfers in opposite directions.
 *
 * <ul>
 *   <li>{@code withdraw.lock-strategy}: {@code none} reads the balance,
 *       checks it and writes the result with nothing in between protecting
 *       it (lost update); the other three are the guide's correct answers.</li>
 *   <li>{@code transfer.unordered-locks}: transfers lock source then
 *       destination, so A to B and B to A can deadlock.</li>
 *   <li>{@code concurrency.race-delay-ms}: a pause between the read and the
 *       write (or between the two locks), widening the window the race
 *       needs; production has no such pause, just a smaller window.</li>
 * </ul>
 */
@LabOnly
@Configuration
public class Case05Lab {

    static final String LOCK_STRATEGY = "withdraw.lock-strategy";
    static final String UNORDERED_LOCKS = "transfer.unordered-locks";
    static final String RACE_DELAY = "concurrency.race-delay-ms";

    @Bean
    LabBreakpoint withdrawLockStrategy() {
        return LabBreakpoint.select(LOCK_STRATEGY, 5,
                "Cómo se protege el saldo en un retiro. none = leer, validar y escribir sin lock (lost update); "
                        + "conditional = UPDATE ... WHERE balance >= x; optimistic = columna version y reintento; "
                        + "pessimistic = SELECT ... FOR UPDATE (producción).",
                "pessimistic", "none", "conditional", "optimistic", "pessimistic");
    }

    @Bean
    LabBreakpoint transferUnorderedLocks() {
        return LabBreakpoint.toggle(UNORDERED_LOCKS, 5,
                "Las transferencias bloquean origen y después destino, sin orden fijo: A→B y B→A a la vez "
                        + "pueden quedar esperándose (deadlock).");
    }

    @Bean
    LabBreakpoint raceDelay() {
        return LabBreakpoint.slider(RACE_DELAY, 5,
                "Pausa entre leer el saldo y escribirlo (o entre los dos locks). Agranda la ventana de la carrera.",
                0, 2_000);
    }

    @Bean
    LabPreset case5LostUpdate() {
        return new LabPreset("case-5-lost-update", "Retiros sin lock: dos retiros gastan el mismo saldo",
                Map.of(LOCK_STRATEGY, "none", RACE_DELAY, "200"));
    }

    @Bean
    LabPreset case5Deadlock() {
        return new LabPreset("case-5-deadlock", "Transferencias cruzadas con locks en cualquier orden",
                Map.of(UNORDERED_LOCKS, "on", RACE_DELAY, "100"));
    }

    @Bean
    LabInvariant negativeBalances() {
        return LabInvariant.sql("negative_balances", 5, "Cuentas con saldo negativo",
                "SELECT count(*) FROM accounts WHERE balance < 0");
    }

    /**
     * Sum over every account of |balance - (credits - debits)| according to
     * its completed ledger entries: money a lost update created or destroyed.
     */
    @Bean
    LabInvariant balanceDrift() {
        return LabInvariant.sql("balance_drift", 5,
                "Diferencia total entre los saldos y lo que explican sus movimientos", """
                SELECT coalesce(sum(abs(a.balance - coalesce(c.total, 0) + coalesce(d.total, 0))), 0)
                  FROM accounts a
                  LEFT JOIN (SELECT destination_account_id AS id, sum(amount) AS total
                               FROM transactions
                              WHERE status = 'COMPLETED' AND destination_account_id IS NOT NULL
                              GROUP BY destination_account_id) c ON c.id = a.id
                  LEFT JOIN (SELECT source_account_id AS id, sum(amount) AS total
                               FROM transactions
                              WHERE status = 'COMPLETED' AND source_account_id IS NOT NULL
                              GROUP BY source_account_id) d ON d.id = a.id
                """);
    }

    @Bean
    @Primary
    BalanceWithdrawal labBalanceWithdrawal(
            LabBreakpoints breakpoints,
            PessimisticBalanceWithdrawal production,
            AccountRepository accountRepository,
            JdbcTemplate jdbc
    ) {
        return new LabBalanceWithdrawal(breakpoints, production, accountRepository, jdbc);
    }

    @Bean
    @Primary
    LabAccountLocker labAccountLocker(LabBreakpoints breakpoints, AccountRepository accountRepository) {
        return new LabAccountLocker(breakpoints, accountRepository);
    }

    static void pause(LabBreakpoints breakpoints) {
        int millis = breakpoints.intValue(RACE_DELAY);
        if (millis > 0) {
            try {
                Thread.sleep(millis);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }
}
