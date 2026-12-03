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
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/** Case 4 (idempotency in the API): retried POSTs. */
@Configuration
public class Case04Idempotency {

    static final BigDecimal INITIAL = new BigDecimal("100.00");
    static final BigDecimal AMOUNT = new BigDecimal("30.00");
    static final BigDecimal EXPECTED = new BigDecimal("70.00");

    /** A client that always sends its withdrawal twice with the same key, like a double click. */
    @Bean
    TrafficAction retriedWithdrawalAction() {
        return CoreTrafficActions.action("withdrawal-retry", 1, pool -> {
            UUID account = pool.any();
            BigDecimal amount = TrafficPool.smallAmount();
            String key = "lab-retry-" + UUID.randomUUID();
            pool.api().withdraw(account, amount, key);
            return pool.api().withdraw(account, amount, key);
        });
    }

    @Bean
    Scenario retryAfterTimeout() {
        return new Scenario() {
            @Override
            public String id() {
                return "case4-retry-after-timeout";
            }

            @Override
            public int labCase() {
                return 4;
            }

            @Override
            public String title() {
                return "El cliente no recibe respuesta y reintenta";
            }

            @Override
            public String description() {
                return "Un cliente con timeout de 1 s pide un retiro de $30 sobre $100. Si no recibe respuesta, "
                        + "reintenta con el mismo Idempotency-Key. Correcto: el saldo queda en $70 haya o no reintento.";
            }

            @Override
            public String brokenPreset() {
                return "case-4-no-idempotency";
            }

            @Override
            public List<String> breakpoints() {
                return List.of("api.idempotency-off", "api.response-delay-ms");
            }

            @Override
            public void run(ScenarioContext context) throws Exception {
                UUID account = context.fundedAccount(INITIAL);
                String key = "lab-c4-" + UUID.randomUUID();
                context.log("Cuenta %s con $100, Idempotency-Key %s", account, key);

                ApiCall first = context.api().withdrawImpatiently(account, AMOUNT, key);
                context.log("Primer intento -> %s en %d ms", first.outcome(), first.millis());

                if (!first.is2xx()) {
                    long delay = responseDelay(context);
                    context.log("Sin respuesta: el cliente espera y reintenta con la misma clave");
                    Thread.sleep(delay + 500);
                    ApiCall retry = context.api().withdraw(account, AMOUNT, key);
                    context.log("Reintento -> %s en %d ms", retry.outcome(), retry.millis());
                    context.check("el reintento obtiene una respuesta exitosa", retry.is2xx(), retry.outcome());
                } else {
                    ApiCall retry = context.api().withdraw(account, AMOUNT, key);
                    context.log("Hubo respuesta; un reintento igual de todos modos -> %s", retry.outcome());
                }

                BigDecimal balance = context.api().balance(account);
                context.check("el dinero sale una sola vez", balance != null && balance.compareTo(EXPECTED) == 0,
                        "saldo " + balance + ", esperado " + EXPECTED);
            }
        };
    }

    @Bean
    Scenario doubleClick() {
        return new Scenario() {
            @Override
            public String id() {
                return "case4-double-click";
            }

            @Override
            public int labCase() {
                return 4;
            }

            @Override
            public String title() {
                return "Doble clic y clave reutilizada";
            }

            @Override
            public String description() {
                return "Envía el mismo retiro de $30 dos veces a la vez con el mismo Idempotency-Key, y después "
                        + "reutiliza la clave con otro monto. Correcto: un solo débito; el segundo pedido recibe "
                        + "409 (en curso) o la misma respuesta, y la clave con otro monto recibe 422.";
            }

            @Override
            public String brokenPreset() {
                return "case-4-no-idempotency";
            }

            @Override
            public List<String> breakpoints() {
                return List.of("api.idempotency-off");
            }

            @Override
            public void run(ScenarioContext context) throws Exception {
                UUID account = context.fundedAccount(INITIAL);
                String key = "lab-c4dc-" + UUID.randomUUID();

                List<ApiCall> clicks = Parallel.run(List.of(
                        () -> context.api().withdraw(account, AMOUNT, key),
                        () -> context.api().withdraw(account, AMOUNT, key)));
                context.log("Dos clics simultáneos: %s", Parallel.summary(clicks));

                ApiCall reused = context.api().withdraw(account, new BigDecimal("31.00"), key);
                context.log("Misma clave con $31 -> %s", reused.outcome());

                BigDecimal balance = context.api().balance(account);
                // What the two clicks took out, leaving aside the $31 if the reused key went through.
                BigDecimal clickDebits = balance == null ? null : INITIAL.subtract(balance)
                        .subtract(reused.is2xx() ? new BigDecimal("31.00") : BigDecimal.ZERO);
                context.check("un solo débito por los dos clics",
                        clickDebits != null && clickDebits.compareTo(AMOUNT) == 0,
                        "los clics debitaron " + clickDebits + ", saldo " + balance);
                context.check("la clave con otro monto se rechaza con 422", reused.status() == 422,
                        reused.outcome() + " " + message(reused.body()));
            }
        };
    }

    private static long responseDelay(ScenarioContext context) {
        for (JsonNode breakpoint : context.lab().breakpoints()) {
            if ("api.response-delay-ms".equals(breakpoint.path("id").asString())) {
                return breakpoint.path("value").asLong(0);
            }
        }
        return 0;
    }

    private static String message(JsonNode body) {
        return body.path("message").asString("");
    }
}
