package com.finflow.labconsole.cases;

import com.finflow.labconsole.client.ApiCall;
import com.finflow.labconsole.scenario.Parallel;
import com.finflow.labconsole.scenario.Scenario;
import com.finflow.labconsole.scenario.ScenarioContext;
import com.finflow.labconsole.traffic.CoreTrafficActions;
import com.finflow.labconsole.traffic.TrafficAction;
import com.finflow.labconsole.traffic.TrafficPool;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

/** Case 5 (concurrency and locking): withdrawals traffic and two guided races. */
@Configuration
public class Case05Concurrency {

    @Bean
    TrafficAction withdrawalAction() {
        return CoreTrafficActions.action("withdrawal", 2, pool -> pool.api().withdraw(pool.any(),
                TrafficPool.smallAmount(), "lab-wd-" + UUID.randomUUID()));
    }

    @Bean
    Scenario concurrentWithdrawals() {
        return new Scenario() {
            @Override
            public String id() {
                return "case5-concurrent-withdrawals";
            }

            @Override
            public int labCase() {
                return 5;
            }

            @Override
            public String title() {
                return "Diez retiros de $80 sobre una cuenta con $100";
            }

            @Override
            public String description() {
                return "Fondea una cuenta con $100 y dispara diez retiros de $80 en el mismo instante. "
                        + "Correcto: se aprueba uno solo (201), los demás reciben 422 y el saldo queda en $20.";
            }

            @Override
            public String brokenPreset() {
                return "case-5-lost-update";
            }

            @Override
            public List<String> breakpoints() {
                return List.of("withdraw.lock-strategy", "concurrency.race-delay-ms");
            }

            @Override
            public void run(ScenarioContext context) throws Exception {
                UUID account = context.fundedAccount(new BigDecimal("100.00"));
                context.log("Cuenta %s con $100", account);

                List<Supplier<ApiCall>> calls = new ArrayList<>();
                for (int i = 0; i < 10; i++) {
                    calls.add(() -> context.api().withdraw(account, new BigDecimal("80.00"),
                            "lab-c5-" + UUID.randomUUID()));
                }
                List<ApiCall> results = Parallel.run(calls);
                long approved = Parallel.count(results, 201);
                context.log("Respuestas: %s", Parallel.summary(results));

                BigDecimal balance = context.api().balance(account);
                BigDecimal explained = new BigDecimal("100.00")
                        .subtract(new BigDecimal("80.00").multiply(BigDecimal.valueOf(approved)));
                context.log("Saldo final %s; los retiros aprobados explican %s", balance, explained);

                context.check("se aprueba un solo retiro", approved == 1, approved + " aprobados");
                context.check("el saldo nunca es negativo", balance != null && balance.signum() >= 0,
                        "saldo " + balance);
                context.check("el saldo coincide con los retiros registrados",
                        balance != null && balance.compareTo(explained) == 0,
                        "saldo " + balance + ", esperado " + explained);
            }
        };
    }

    @Bean
    Scenario crossedTransfers() {
        return new Scenario() {
            @Override
            public String id() {
                return "case5-crossed-transfers";
            }

            @Override
            public int labCase() {
                return 5;
            }

            @Override
            public String title() {
                return "Transferencias cruzadas A→B y B→A";
            }

            @Override
            public String description() {
                return "Dos cuentas con $1000 se transfieren $1 entre sí, 20 veces en cada dirección y todas a la vez. "
                        + "Correcto: todas se aplican (esperando el lock cuando hace falta) y ninguna falla.";
            }

            @Override
            public String brokenPreset() {
                return "case-5-deadlock";
            }

            @Override
            public List<String> breakpoints() {
                return List.of("transfer.unordered-locks", "concurrency.race-delay-ms");
            }

            @Override
            public void run(ScenarioContext context) throws Exception {
                UUID a = context.fundedAccount(new BigDecimal("1000.00"));
                UUID b = context.fundedAccount(new BigDecimal("1000.00"));
                context.log("Cuentas A=%s y B=%s con $1000", a, b);

                List<Supplier<ApiCall>> calls = new ArrayList<>();
                for (int i = 0; i < 20; i++) {
                    calls.add(() -> context.api().transfer(a, b, BigDecimal.ONE, "lab-c5x-" + UUID.randomUUID()));
                    calls.add(() -> context.api().transfer(b, a, BigDecimal.ONE, "lab-c5x-" + UUID.randomUUID()));
                }
                List<ApiCall> results = Parallel.run(calls);
                long applied = Parallel.count(results, 201);
                long failed = results.stream().filter(r -> r.status() >= 500 || r.status() == 0).count();
                context.log("Respuestas: %s", Parallel.summary(results));
                results.stream().filter(r -> r.status() >= 500).findFirst()
                        .ifPresent(r -> context.log("Ejemplo de falla: %s", r.body()));

                BigDecimal balanceA = context.api().balance(a);
                BigDecimal balanceB = context.api().balance(b);
                context.log("Saldos finales A=%s B=%s", balanceA, balanceB);

                context.check("ninguna transferencia falla", failed == 0,
                        failed + " de 40 fallaron (deadlock detectado por PostgreSQL)");
                context.check("se aplican las 40", applied == 40, applied + " aplicadas");
                context.check("el dinero se conserva",
                        balanceA != null && balanceB != null
                                && balanceA.add(balanceB).compareTo(new BigDecimal("2000")) == 0,
                        "A+B = " + (balanceA == null || balanceB == null ? "?" : balanceA.add(balanceB)));
            }
        };
    }
}
