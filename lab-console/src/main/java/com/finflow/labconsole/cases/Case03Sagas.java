package com.finflow.labconsole.cases;

import com.finflow.labconsole.client.ApiCall;
import com.finflow.labconsole.scenario.Scenario;
import com.finflow.labconsole.scenario.ScenarioContext;
import com.finflow.labconsole.traffic.CoreTrafficActions;
import com.finflow.labconsole.traffic.TrafficAction;
import com.finflow.labconsole.traffic.TrafficPool;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/** Case 3 (sagas): transfers to another bank, some of them rejected. */
@Configuration
public class Case03Sagas {

    static final Set<String> TERMINAL = Set.of("COMPLETED", "FAILED");

    /** One in ten goes to an account the fake bank rejects, so compensations happen under load too. */
    @Bean
    TrafficAction externalTransferAction() {
        return CoreTrafficActions.action("external-transfer", 1, pool -> {
            boolean rejected = ThreadLocalRandom.current().nextInt(10) == 0;
            return pool.api().startExternalTransfer(pool.any(), TrafficPool.smallAmount(),
                    (rejected ? "REJECT-" : "AR-") + ThreadLocalRandom.current().nextInt(100_000),
                    "lab-ext-" + UUID.randomUUID());
        });
    }

    @Bean
    Scenario sagaPaidAndRejected() {
        return new Scenario() {
            @Override
            public String id() {
                return "case3-saga";
            }

            @Override
            public int labCase() {
                return 3;
            }

            @Override
            public String title() {
                return "Una transferencia pagada y una rechazada por el otro banco";
            }

            @Override
            public String description() {
                return "Desde una cuenta con $100 envía $30 a una cuenta que el banco paga y $40 a una que rechaza. "
                        + "Correcto: la primera termina COMPLETED, la segunda FAILED con el débito devuelto una sola "
                        + "vez, y el saldo final es $70.";
            }

            @Override
            public String brokenPreset() {
                return "case-3-double-refund";
            }

            @Override
            public List<String> breakpoints() {
                return List.of("saga.no-compensation", "saga.compensation-not-idempotent", "saga.crash-after-refund");
            }

            @Override
            public void run(ScenarioContext context) throws Exception {
                UUID account = context.fundedAccount(new BigDecimal("100.00"));
                double doubleBefore = context.invariant("double_refunds");
                double unrefundedBefore = context.invariant("unrefunded_failures");

                ApiCall paid = ScenarioContext.require(context.api().startExternalTransfer(account,
                        new BigDecimal("30.00"), "AR-" + UUID.randomUUID().toString().substring(0, 8),
                        "lab-c3-" + UUID.randomUUID()), "external transfer");
                ApiCall rejected = ScenarioContext.require(context.api().startExternalTransfer(account,
                        new BigDecimal("40.00"), "REJECT-" + UUID.randomUUID().toString().substring(0, 8),
                        "lab-c3-" + UUID.randomUUID()), "external transfer");
                context.log("Saldo después de los dos débitos: %s", context.api().balance(account));

                JsonNode paidFinal = waitForEnd(context, UUID.fromString(paid.text("id")));
                JsonNode rejectedFinal = waitForEnd(context, UUID.fromString(rejected.text("id")));
                // Give a retried compensation time to run twice, if it is going to.
                Thread.sleep(5000);

                BigDecimal balance = context.api().balance(account);
                double doubleRefunds = context.invariant("double_refunds") - doubleBefore;
                double unrefunded = context.invariant("unrefunded_failures") - unrefundedBefore;
                context.log("Saldo final %s; reembolsos dobles %.0f; fallidas sin reembolso %.0f",
                        balance, doubleRefunds, unrefunded);

                context.check("la pagada termina COMPLETED", "COMPLETED".equals(paidFinal.path("state").asString()),
                        paidFinal.path("state").asString());
                context.check("la rechazada termina FAILED", "FAILED".equals(rejectedFinal.path("state").asString()),
                        rejectedFinal.path("state").asString() + " " + rejectedFinal.path("failureReason").asString());
                context.check("el débito rechazado se devuelve exactamente una vez",
                        balance != null && balance.compareTo(new BigDecimal("70.00")) == 0,
                        "saldo " + balance + ", esperado 70.00");
                context.check("ninguna saga reembolsa dos veces ni se queda sin reembolso",
                        doubleRefunds == 0 && unrefunded == 0,
                        String.format("dobles %.0f, sin reembolso %.0f", doubleRefunds, unrefunded));
            }
        };
    }

    static JsonNode waitForEnd(ScenarioContext context, UUID id) throws InterruptedException {
        String last = null;
        for (int i = 0; i < 60; i++) {
            ApiCall call = context.api().externalTransfer(id);
            String state = call.text("state");
            if (!state.equals(last)) {
                context.log("Saga %s: %s", id.toString().substring(0, 8), state);
                last = state;
            }
            if (TERMINAL.contains(state)) {
                return call.body();
            }
            Thread.sleep(1000);
        }
        return context.api().externalTransfer(id).body();
    }
}
