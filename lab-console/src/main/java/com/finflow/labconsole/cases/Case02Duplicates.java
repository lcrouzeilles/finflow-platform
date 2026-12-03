package com.finflow.labconsole.cases;

import com.finflow.labconsole.client.ApiCall;
import com.finflow.labconsole.scenario.Scenario;
import com.finflow.labconsole.scenario.ScenarioContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Case 2 (duplicate messages): redelivered payout commands and a poison message. */
@Configuration
public class Case02Duplicates {

    @Bean
    Scenario redelivery() {
        return new Scenario() {
            @Override
            public String id() {
                return "case2-redelivery";
            }

            @Override
            public int labCase() {
                return 2;
            }

            @Override
            public String title() {
                return "El comando de pago llega dos veces";
            }

            @Override
            public String description() {
                return "Envía $30 a otro banco. Con consumer.crash-before-ack el consumidor de pagos procesa el "
                        + "comando, se cae antes del ack y Kafka se lo reentrega. Correcto: el banco paga una sola vez.";
            }

            @Override
            public String brokenPreset() {
                return "case-2-duplicates";
            }

            @Override
            public List<String> breakpoints() {
                return List.of("consumer.no-dedup", "consumer.crash-before-ack");
            }

            @Override
            public void run(ScenarioContext context) throws Exception {
                UUID account = context.fundedAccount(new BigDecimal("100.00"));
                double before = context.invariant("duplicate_payouts");
                ApiCall started = ScenarioContext.require(context.api().startExternalTransfer(account,
                        new BigDecimal("30.00"), "AR-" + UUID.randomUUID().toString().substring(0, 8),
                        "lab-c2-" + UUID.randomUUID()), "external transfer");

                JsonNode end = Case03Sagas.waitForEnd(context, UUID.fromString(started.text("id")));
                Thread.sleep(3000);
                double duplicates = context.invariant("duplicate_payouts") - before;
                context.log("Pagos duplicados en el banco: %.0f", duplicates);

                context.check("la transferencia se completa", "COMPLETED".equals(end.path("state").asString()),
                        end.path("state").asString());
                context.check("el banco paga una sola vez", duplicates == 0,
                        String.format("%.0f pagos de más", duplicates));
            }
        };
    }

    @Bean
    Scenario poisonMessage() {
        return new Scenario() {
            @Override
            public String id() {
                return "case2-poison-message";
            }

            @Override
            public int labCase() {
                return 2;
            }

            @Override
            public String title() {
                return "Un mensaje venenoso delante de otros cinco";
            }

            @Override
            public String description() {
                return "Envía un pago que el banco siempre rechaza con 500 (cuenta POISON) y detrás cinco normales. "
                        + "Correcto: el venenoso se reintenta unas veces, va a la dead letter queue, y los cinco "
                        + "normales se completan en segundos.";
            }

            @Override
            public String brokenPreset() {
                return "case-2-poison-blocks";
            }

            @Override
            public List<String> breakpoints() {
                return List.of("consumer.no-dlq");
            }

            @Override
            public void run(ScenarioContext context) throws Exception {
                UUID account = context.fundedAccount(new BigDecimal("100.00"));
                ScenarioContext.require(context.api().startExternalTransfer(account, BigDecimal.ONE,
                        "POISON-" + UUID.randomUUID().toString().substring(0, 8), "lab-c2p-" + UUID.randomUUID()),
                        "poison transfer");
                List<UUID> normal = new ArrayList<>();
                for (int i = 0; i < 5; i++) {
                    normal.add(UUID.fromString(ScenarioContext.require(context.api().startExternalTransfer(account,
                            BigDecimal.ONE, "AR-" + i, "lab-c2n-" + UUID.randomUUID()), "transfer").text("id")));
                }
                context.log("Enviados: 1 venenoso y 5 normales; esperando hasta 40 s…");

                long completed = 0;
                for (int second = 0; second < 40 && completed < normal.size(); second += 2) {
                    Thread.sleep(2000);
                    completed = normal.stream()
                            .filter(id -> "COMPLETED".equals(context.api().externalTransfer(id).text("state")))
                            .count();
                }
                context.log("Normales completadas: %d de %d", completed, normal.size());
                context.check("el mensaje venenoso no bloquea a los demás", completed == normal.size(),
                        completed + " de " + normal.size() + " completadas en 40 s");
            }
        };
    }
}
