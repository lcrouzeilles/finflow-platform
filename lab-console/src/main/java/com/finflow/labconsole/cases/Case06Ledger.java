package com.finflow.labconsole.cases;

import com.finflow.labconsole.client.ApiCall;
import com.finflow.labconsole.scenario.Scenario;
import com.finflow.labconsole.scenario.ScenarioContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Case 6 (ledger and reconciliation): can every balance be explained? */
@Configuration
public class Case06Ledger {

    @Bean
    Scenario explainBalance() {
        return new Scenario() {
            @Override
            public String id() {
                return "case6-explain-balance";
            }

            @Override
            public int labCase() {
                return 6;
            }

            @Override
            public String title() {
                return "Explicar un saldo asiento por asiento";
            }

            @Override
            public String description() {
                return "Deposita $100 en A, transfiere $30 a B y retira $20 de A. Después muestra el ledger de cada "
                        + "cuenta. Correcto: cada saldo es exactamente créditos − débitos de sus asientos.";
            }

            @Override
            public String brokenPreset() {
                return "case-6-mutable-balance";
            }

            @Override
            public List<String> breakpoints() {
                return List.of("ledger.skip-entries");
            }

            @Override
            public void run(ScenarioContext context) {
                UUID a = context.fundedAccount(new BigDecimal("100.00"));
                UUID b = context.fundedAccount(BigDecimal.ZERO);
                ScenarioContext.require(context.api().transfer(a, b, new BigDecimal("30.00"),
                        "lab-c6-" + UUID.randomUUID()), "transfer");
                ScenarioContext.require(context.api().withdraw(a, new BigDecimal("20.00"),
                        "lab-c6w-" + UUID.randomUUID()), "withdrawal");

                for (UUID account : List.of(a, b)) {
                    JsonNode ledger = context.lab().get("/lab/ledger/accounts/" + account);
                    BigDecimal balance = ledger.path("balance").decimalValue();
                    BigDecimal ledgerBalance = ledger.path("ledgerBalance").decimalValue();
                    context.log("Cuenta %s: saldo %s, ledger %s", account, balance, ledgerBalance);
                    for (JsonNode entry : ledger.path("entries")) {
                        context.log("   %-6s %10s  contra %s", entry.path("direction").asString(),
                                entry.path("amount").asString(), entry.path("counterpart").asString());
                    }
                    context.check("el saldo de " + account.toString().substring(0, 8) + " se explica con sus asientos",
                            balance.compareTo(ledgerBalance) == 0, "saldo " + balance + ", ledger " + ledgerBalance);
                }
            }
        };
    }

    @Bean
    Scenario manualCorrection() {
        return new Scenario() {
            @Override
            public String id() {
                return "case6-manual-correction";
            }

            @Override
            public int labCase() {
                return 6;
            }

            @Override
            public String title() {
                return "Una corrección manual y la conciliación";
            }

            @Override
            public String description() {
                return "Un operador acredita $25 de compensación a una cuenta con $100 y se corre la conciliación. "
                        + "Correcto: la corrección es un asiento con motivo y autor, y la conciliación no encuentra "
                        + "diferencias. Con UPDATE directo, el saldo cambia sin explicación y la conciliación lo detecta.";
            }

            @Override
            public String brokenPreset() {
                return "case-6-mutable-balance";
            }

            @Override
            public List<String> breakpoints() {
                return List.of("ledger.admin-direct-adjust");
            }

            @Override
            public void run(ScenarioContext context) {
                UUID account = context.fundedAccount(new BigDecimal("100.00"));
                JsonNode adjustment = context.lab().post("/admin/accounts/" + account + "/adjustments",
                        Map.of("amount", new BigDecimal("25.00"), "reason", "Compensación por cobro duplicado"));
                context.log("Ajuste: asiento %s, saldo %s", adjustment.path("journalId").asString("(ninguno)"),
                        adjustment.path("balance").asString());

                JsonNode discrepancies = context.lab().post("/lab/ledger/reconcile");
                boolean flagged = false;
                for (JsonNode row : discrepancies) {
                    if (account.toString().equals(row.path("account_id").asString())) {
                        flagged = true;
                        context.log("La conciliación marca la cuenta: saldo %s, ledger %s, diferencia %s",
                                row.path("balance").asString(), row.path("ledger_balance").asString(),
                                row.path("difference").asString());
                    }
                }
                ApiCall read = context.api().account(account);
                context.check("la corrección quedó registrada como asiento",
                        !adjustment.path("journalId").isNull() && adjustment.hasNonNull("journalId"),
                        "journalId " + adjustment.path("journalId").asString("null"));
                context.check("el saldo coincide con el ledger según la conciliación", !flagged,
                        flagged ? "cuenta con diferencia" : "sin diferencias");
                context.log("Saldo visible para el cliente: %s", read.body().path("balance").asString());
            }
        };
    }
}
