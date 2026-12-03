package com.finflow.labconsole.cases;

import com.finflow.labconsole.client.ApiCall;
import com.finflow.labconsole.scenario.Parallel;
import com.finflow.labconsole.scenario.Scenario;
import com.finflow.labconsole.scenario.ScenarioContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

/** Case 7 (resilience): does a slow Stripe slow down what never calls it? */
@Configuration
public class Case07Resilience {

    static final long TRANSFER_BUDGET_MS = 3000;

    @Bean
    Scenario slowDependency() {
        return new Scenario() {
            @Override
            public String id() {
                return "case7-slow-dependency";
            }

            @Override
            public int labCase() {
                return 7;
            }

            @Override
            public String title() {
                return "Stripe lento y transferencias que no lo usan";
            }

            @Override
            public String description() {
                return "Lanza 15 depósitos (que llaman a Stripe) y 20 transferencias (que no) al mismo tiempo. "
                        + "Con Stripe lento los depósitos tardan, como corresponde. Correcto: las transferencias "
                        + "siguen respondiendo en menos de 3 s.";
            }

            @Override
            public String brokenPreset() {
                return "case-7-cascade";
            }

            @Override
            public List<String> breakpoints() {
                return List.of("stripe.latency-ms", "stripe.call-inside-tx", "stripe.no-circuit-breaker");
            }

            @Override
            public void run(ScenarioContext context) throws Exception {
                UUID depositAccount = context.fundedAccount(BigDecimal.ZERO);
                UUID a = context.fundedAccount(new BigDecimal("1000.00"));
                UUID b = context.fundedAccount(BigDecimal.ZERO);

                List<Supplier<ApiCall>> calls = new ArrayList<>();
                for (int i = 0; i < 15; i++) {
                    calls.add(() -> context.api().requestDeposit(depositAccount, BigDecimal.TEN,
                            "lab-c7d-" + UUID.randomUUID()));
                }
                for (int i = 0; i < 20; i++) {
                    calls.add(() -> {
                        sleepQuietly(500);
                        return context.api().transfer(a, b, BigDecimal.ONE, "lab-c7t-" + UUID.randomUUID());
                    });
                }
                List<ApiCall> results = Parallel.run(calls);
                List<ApiCall> deposits = results.subList(0, 15);
                List<ApiCall> transfers = results.subList(15, results.size());

                long slowestDeposit = deposits.stream().mapToLong(ApiCall::millis).max().orElse(0);
                long slowestTransfer = transfers.stream().mapToLong(ApiCall::millis).max().orElse(0);
                context.log("Depósitos: %s; el más lento %d ms", Parallel.summary(deposits), slowestDeposit);
                context.log("Transferencias: %s; la más lenta %d ms", Parallel.summary(transfers), slowestTransfer);

                context.check("todas las transferencias se aceptan", Parallel.count(transfers, 201) == transfers.size(),
                        Parallel.summary(transfers));
                context.check("las transferencias no esperan a Stripe", slowestTransfer < TRANSFER_BUDGET_MS,
                        "la más lenta tardó " + slowestTransfer + " ms (presupuesto " + TRANSFER_BUDGET_MS + " ms)");
            }
        };
    }

    private static void sleepQuietly(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
