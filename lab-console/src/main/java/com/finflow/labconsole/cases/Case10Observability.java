package com.finflow.labconsole.cases;

import com.finflow.labconsole.client.ApiCall;
import com.finflow.labconsole.client.ObservabilityClient;
import com.finflow.labconsole.scenario.Scenario;
import com.finflow.labconsole.scenario.ScenarioContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Case 10 (observability): follow one transfer through logs and traces. */
@Configuration
public class Case10Observability {

    static final String JOURNAL_TAG = "finflow.journal.id";

    @Bean
    Scenario findTheTransfer(ObservabilityClient observability) {
        return new Scenario() {
            @Override
            public String id() {
                return "case10-find-the-transfer";
            }

            @Override
            public int labCase() {
                return 10;
            }

            @Override
            public String title() {
                return "¿Dónde quedó la transferencia?";
            }

            @Override
            public String description() {
                return "Envía $20 a otro banco y, con solo su id, la busca en Tempo y en Loki. Correcto: un único "
                        + "trace une el pedido HTTP con la publicación del outbox, el consumidor de pagos y el banco, "
                        + "y cada línea de log sobre ella lleva el correlation id.";
            }

            @Override
            public String brokenPreset() {
                return "case-10-blind";
            }

            @Override
            public List<String> breakpoints() {
                return List.of("trace.drop-propagation", "logs.no-correlation");
            }

            @Override
            public void run(ScenarioContext context) throws Exception {
                UUID account = context.fundedAccount(new BigDecimal("100.00"));
                ApiCall started = ScenarioContext.require(context.api().startExternalTransfer(account,
                        new BigDecimal("20.00"), "AR-" + UUID.randomUUID().toString().substring(0, 8),
                        "lab-c10-" + UUID.randomUUID()), "external transfer");
                String id = started.text("id");
                Case03Sagas.waitForEnd(context, UUID.fromString(id));
                context.log("Transferencia %s terminada; esperando que Tempo y Loki la indexen…", id);
                Thread.sleep(15_000);

                Optional<String> trace = observability.traceWithAttribute(JOURNAL_TAG, id);
                List<String> spans = trace.map(observability::spansOf).orElse(List.of());
                context.log("Trace %s con %d spans", trace.orElse("(ninguno)"), spans.size());
                spans.stream().distinct().limit(25).forEach(span -> context.log("   %s", span));
                boolean publish = spans.stream().anyMatch(s -> s.contains("outbox publish"));
                boolean consumer = spans.stream().anyMatch(s -> s.contains("finflow.payout.requested"));

                List<ObservabilityClient.LogLine> lines = observability.logsContaining(id);
                long correlated = lines.stream()
                        .filter(l -> l.labels().containsKey("correlationId") || l.line().contains("\"correlationId\""))
                        .count();
                context.log("Líneas de log con el id: %d; con correlation id: %d", lines.size(), correlated);

                context.check("Tempo encuentra el trace por el id de la transferencia", trace.isPresent(),
                        trace.orElse("no encontrado"));
                context.check("el mismo trace incluye la publicación y el consumidor del pago", publish && consumer,
                        "outbox publish: " + publish + ", consumidor: " + consumer);
                context.check("todos los logs de la transferencia llevan el correlation id",
                        !lines.isEmpty() && correlated == lines.size(), correlated + " de " + lines.size());
            }
        };
    }
}
