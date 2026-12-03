package com.finflow.labconsole.cases;

import com.finflow.labconsole.client.ApiCall;
import com.finflow.labconsole.client.FinflowApiClient;
import com.finflow.labconsole.config.LabConsoleProperties;
import com.finflow.labconsole.scenario.Scenario;
import com.finflow.labconsole.scenario.ScenarioContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Case 8 (webhooks): the console plays the external bank and sends forged, repeated and late notices. */
@Configuration
public class Case08Webhooks {

    @Bean
    Scenario bankNotifications(LabConsoleProperties properties) {
        String secret = properties.bankWebhookSecret();
        return new Scenario() {
            @Override
            public String id() {
                return "case8-bank-notifications";
            }

            @Override
            public int labCase() {
                return 8;
            }

            @Override
            public String title() {
                return "Avisos del banco: uno falso, uno repetido y uno tardío";
            }

            @Override
            public String description() {
                return "Una transferencia de $30 a otro banco se completa. Después llegan: un aviso de devolución "
                        + "falsificado, el aviso de devolución real dos veces, y un aviso de pago atrasado. Correcto: "
                        + "el falso se rechaza, la devolución se aplica una sola vez (saldo de nuevo en $100) y el "
                        + "aviso tardío no cambia nada.";
            }

            @Override
            public String brokenPreset() {
                return "case-8-trusting-webhooks";
            }

            @Override
            public List<String> breakpoints() {
                return List.of("webhook.no-signature", "webhook.no-inbox", "webhook.last-write-wins");
            }

            @Override
            public void run(ScenarioContext context) throws Exception {
                UUID account = context.fundedAccount(new BigDecimal("100.00"));
                ApiCall started = ScenarioContext.require(context.api().startExternalTransfer(account,
                        new BigDecimal("30.00"), "AR-" + UUID.randomUUID().toString().substring(0, 8),
                        "lab-c8-" + UUID.randomUUID()), "external transfer");
                UUID payout = UUID.fromString(started.text("id"));
                JsonNode completed = Case03Sagas.waitForEnd(context, payout);
                context.log("Transferencia %s; saldo %s", completed.path("state").asString(),
                        context.api().balance(account));

                ApiCall forged = send(context, notice("evt-forged-" + UUID.randomUUID(), "payout.returned", payout),
                        "t=" + Instant.now().getEpochSecond() + ",v1=" + "ab".repeat(32));
                context.log("Aviso falsificado -> %s", forged.outcome());
                Thread.sleep(4000);

                String returned = notice("evt-returned-" + UUID.randomUUID(), "payout.returned", payout);
                ApiCall first = send(context, returned, sign(secret, returned));
                waitForState(context, payout, "FAILED");
                ApiCall repeated = send(context, returned, sign(secret, returned));
                context.log("Devolución real -> %s %s; repetida -> %s %s", first.outcome(), first.text("outcome"),
                        repeated.outcome(), repeated.text("outcome"));
                Thread.sleep(4000);

                String latePaid = notice("evt-paid-" + UUID.randomUUID(), "payout.paid", payout);
                ApiCall late = send(context, latePaid, sign(secret, latePaid));
                context.log("Pago tardío -> %s %s", late.outcome(), late.text("outcome"));
                Thread.sleep(4000);

                String finalState = context.api().externalTransfer(payout).text("state");
                BigDecimal balance = context.api().balance(account);
                context.log("Estado final %s; saldo %s", finalState, balance);

                context.check("el aviso falsificado se rechaza", forged.status() == 400, forged.outcome());
                context.check("la devolución se aplica una sola vez",
                        balance != null && balance.compareTo(new BigDecimal("100.00")) == 0,
                        "saldo " + balance + ", esperado 100.00");
                context.check("el aviso tardío no retrocede la saga", "FAILED".equals(finalState), finalState);
            }
        };
    }

    private static ApiCall send(ScenarioContext context, String body, String signature) {
        return context.api().callAnonymous(HttpMethod.POST, "/webhooks/bank", body,
                Map.of("Bank-Signature", signature));
    }

    private static void waitForState(ScenarioContext context, UUID payout, String state) throws InterruptedException {
        for (int i = 0; i < 30; i++) {
            if (state.equals(context.api().externalTransfer(payout).text("state"))) {
                return;
            }
            Thread.sleep(1000);
        }
    }

    static String notice(String eventId, String type, UUID payout) {
        return "{\"eventId\":\"" + eventId + "\",\"type\":\"" + type + "\",\"payoutId\":\"" + payout
                + "\",\"reason\":\"La cuenta del beneficiario está cerrada\"}";
    }

    static String sign(String secret, String body) {
        long t = Instant.now().getEpochSecond();
        return "t=" + t + ",v1=" + FinflowApiClient.hmacSha256Hex(secret, t + "." + body);
    }
}
