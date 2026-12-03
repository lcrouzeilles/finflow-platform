package com.finflow.transaction_service.lab.case07;

import com.finflow.transaction_service.lab.LabBreakpoint;
import com.finflow.transaction_service.lab.LabOnly;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Case 7 (resilience): latency on the service's dependencies. The service
 * only stores these values; lab-console turns them into Toxiproxy toxics on
 * the connections the service uses (lab/toxiproxy.json), so the slowness is
 * real network slowness, not a sleep in the code.
 */
@LabOnly
@Configuration
public class Case07NetworkBreakpoints {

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
}
