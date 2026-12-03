package com.finflow.transaction_service.lab.case07;

import com.finflow.transaction_service.lab.LabBreakpoint;
import com.finflow.transaction_service.lab.LabBreakpoints;
import com.finflow.transaction_service.lab.LabInvariant;
import com.finflow.transaction_service.lab.LabOnly;
import com.finflow.transaction_service.lab.LabPreset;
import com.finflow.transaction_service.payment.stripe.StripeCheckoutGateway;
import com.finflow.transaction_service.payment.stripe.StripeSdkCheckoutGateway;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.search.Search;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

import java.util.Map;

/**
 * Case 7 (resilience): a slow dependency that takes everything down.
 *
 * <p>Latency on the service's dependencies is real network latency: the
 * service only stores these values and lab-console turns them into
 * Toxiproxy toxics on the connections the service uses
 * (lab/toxiproxy.json). The other breakpoints undo the protections around
 * the one synchronous dependency in a request, Stripe in POST /deposits:
 *
 * <ul>
 *   <li>{@code stripe.call-inside-tx}: the call to Stripe happens while
 *       holding a database connection, as if inside the deposit's
 *       transaction. A slow Stripe then drains the connection pool, and
 *       transfers, which never call Stripe, wait for connections too.</li>
 *   <li>{@code stripe.no-circuit-breaker}: the breaker is disabled, so every
 *       deposit pays the full timeout and retries even when Stripe is
 *       clearly down.</li>
 * </ul>
 */
@LabOnly
@Configuration
public class Case07NetworkBreakpoints {

    static final String CALL_INSIDE_TX = "stripe.call-inside-tx";
    static final String NO_CIRCUIT_BREAKER = "stripe.no-circuit-breaker";

    @Bean
    LabBreakpoint databaseLatency() {
        return LabBreakpoint.slider("db.latency-ms", 7,
                "Latencia agregada a cada respuesta de PostgreSQL (Toxiproxy). Todo lo que usa la base se frena.",
                0, 5_000);
    }

    @Bean
    LabBreakpoint redisLatency() {
        return LabBreakpoint.slider("redis.latency-ms", 7,
                "Latencia agregada a Redis (Toxiproxy). La caché de cuentas pasa a ser más lenta que la base.",
                0, 5_000);
    }

    @Bean
    LabBreakpoint stripeLatency() {
        return LabBreakpoint.slider("stripe.latency-ms", 7,
                "Latencia agregada a Stripe (Toxiproxy). Los depósitos esperan al proveedor externo.",
                0, 15_000);
    }

    @Bean
    LabBreakpoint bankLatency() {
        return LabBreakpoint.slider("bank.latency-ms", 7,
                "Latencia agregada al banco externo (Toxiproxy). Los pagos de transferencias externas esperan.",
                0, 15_000);
    }

    @Bean
    LabBreakpoint stripeCallInsideTx() {
        return LabBreakpoint.toggle(CALL_INSIDE_TX, 7,
                "La llamada a Stripe se hace con una conexión de la base tomada: con Stripe lento se agota el pool "
                        + "y hasta las transferencias esperan.");
    }

    @Bean
    LabBreakpoint stripeNoCircuitBreaker() {
        return LabBreakpoint.toggle(NO_CIRCUIT_BREAKER, 7,
                "Desactiva el circuit breaker de Stripe: cada depósito espera el timeout completo y los "
                        + "reintentos aunque Stripe esté caído.");
    }

    @Bean
    LabPreset case7Cascade() {
        return new LabPreset("case-7-cascade", "Stripe lento y llamado dentro de una transacción: falla en cascada",
                Map.of("stripe.latency-ms", "8000", CALL_INSIDE_TX, "on"));
    }

    @Bean
    LabPreset case7SlowButIsolated() {
        return new LabPreset("case-7-slow-but-isolated",
                "Stripe lento, llamado sin conexión tomada: solo los depósitos se frenan",
                Map.of("stripe.latency-ms", "8000"));
    }

    /** Threads waiting for a database connection right now: 0 while the pool keeps up. */
    @Bean
    LabInvariant connectionPoolWaits(MeterRegistry meterRegistry) {
        return new LabInvariant("connection_pool_waits", 7, "Hilos esperando una conexión a la base en este momento",
                jdbc -> Search.in(meterRegistry).name("hikaricp.connections.pending").gauges().stream()
                        .mapToDouble(g -> g.value()).sum());
    }

    @Bean
    @Primary
    StripeCheckoutGateway labStripeCheckoutGateway(
            StripeSdkCheckoutGateway production,
            LabBreakpoints breakpoints,
            JdbcTemplate jdbc,
            PlatformTransactionManager transactionManager,
            CircuitBreakerRegistry circuitBreakers
    ) {
        return new LabStripeCheckoutGateway(production, breakpoints, jdbc, transactionManager, circuitBreakers);
    }
}
