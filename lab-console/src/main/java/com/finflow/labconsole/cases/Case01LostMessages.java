package com.finflow.labconsole.cases;

import com.finflow.labconsole.client.ApiCall;
import com.finflow.labconsole.scenario.Scenario;
import com.finflow.labconsole.scenario.ScenarioContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/** Case 1 (lost messages): transfers whose event never reaches Kafka. */
@Configuration
public class Case01LostMessages {

    /** The service's lost-event grace period (application-lab.properties) plus a margin. */
    static final int WAIT_FOR_EVENTS_SECONDS = 15;

    @Bean
    Scenario lostEvents() {
        return new Scenario() {
            @Override
            public String id() {
                return "case1-lost-events";
            }

            @Override
            public int labCase() {
                return 1;
            }

            @Override
            public String title() {
                return "Veinte transferencias y sus eventos";
            }

            @Override
            public String description() {
                return "Hace 20 transferencias y espera a que el auditor del lab (un consumidor independiente de "
                        + "Kafka) reciba sus eventos. Correcto: ningún evento se pierde. Con el relay detenido los "
                        + "eventos se demoran en el outbox pero no se pierden.";
            }

            @Override
            public String brokenPreset() {
                return "case-1-dual-write";
            }

            @Override
            public List<String> breakpoints() {
                return List.of("outbox.bypass", "dualwrite.crash-pct", "relay.paused");
            }

            @Override
            public void run(ScenarioContext context) throws Exception {
                UUID a = context.fundedAccount(new BigDecimal("1000.00"));
                UUID b = context.fundedAccount(BigDecimal.ZERO);
                double lostBefore = context.invariant("lost_events");

                int accepted = 0;
                for (int i = 0; i < 20; i++) {
                    ApiCall call = context.api().transfer(a, b, BigDecimal.ONE, "lab-c1-" + UUID.randomUUID());
                    if (call.status() == 201) {
                        accepted++;
                    }
                }
                context.log("%d de 20 transferencias aceptadas; esperando %d s a que lleguen los eventos…",
                        accepted, WAIT_FOR_EVENTS_SECONDS);
                Thread.sleep(WAIT_FOR_EVENTS_SECONDS * 1000L);

                double lost = context.invariant("lost_events") - lostBefore;
                context.log("Eventos perdidos en esta corrida: %.0f", lost);
                context.check("todas las transferencias se aceptan", accepted == 20, accepted + " de 20");
                context.check("ningún evento se pierde", lost == 0, String.format("%.0f perdidos", lost));
            }
        };
    }

    @Bean
    Scenario crashAfterCommit() {
        return new Scenario() {
            @Override
            public String id() {
                return "case1-crash-after-commit";
            }

            @Override
            public int labCase() {
                return 1;
            }

            @Override
            public String title() {
                return "El proceso muere justo después del COMMIT";
            }

            @Override
            public String description() {
                return "Antes de correrlo, prendé crash.next-commit (y outbox.bypass para ver el dual write). "
                        + "Hace una transferencia: el servicio muere después de confirmarla, el contenedor se "
                        + "reinicia y el escenario espera a que vuelva. Correcto: la transferencia existe y su "
                        + "evento llega igual (el outbox lo publica al volver).";
            }

            @Override
            public List<String> breakpoints() {
                return List.of("crash.next-commit", "outbox.bypass");
            }

            @Override
            public void run(ScenarioContext context) throws Exception {
                UUID a = context.fundedAccount(new BigDecimal("100.00"));
                UUID b = context.fundedAccount(BigDecimal.ZERO);
                double lostBefore = context.invariant("lost_events");

                ApiCall call = context.api().transfer(a, b, BigDecimal.TEN, "lab-c1c-" + UUID.randomUUID());
                context.log("POST /transfers -> %s %s", call.outcome(), call.error() == null ? "" : call.error());

                BigDecimal balance = null;
                for (int attempt = 0; attempt < 90 && balance == null; attempt++) {
                    balance = context.api().balance(b);
                    if (balance == null) {
                        Thread.sleep(2000);
                    }
                }
                context.log("El servicio responde de nuevo; saldo del destino: %s", balance);

                // After a crash the consumers rejoin their groups first, so a
                // published event can take a while to be consumed: wait for it.
                double lost = 0;
                for (int waited = 0; waited <= 90; waited += 5) {
                    Thread.sleep(5000);
                    lost = context.invariant("lost_events") - lostBefore;
                    if (waited >= WAIT_FOR_EVENTS_SECONDS && lost == 0) {
                        break;
                    }
                }
                context.check("la transferencia quedó confirmada", balance != null
                        && balance.compareTo(BigDecimal.TEN) == 0, "saldo destino " + balance);
                context.check("su evento no se perdió", lost == 0, String.format("%.0f perdidos", lost));
            }
        };
    }
}
