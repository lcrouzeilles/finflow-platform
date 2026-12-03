package com.finflow.labconsole.breakpoint;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * The network breakpoints, matching the slider breakpoints the service
 * declares for case 7 (lab.case07.Case07Breakpoints).
 */
@Configuration
public class NetworkFaultsConfig {

    @Bean
    NetworkFault databaseLatency() {
        return NetworkFault.latency("db.latency-ms", "postgres");
    }

    @Bean
    NetworkFault redisLatency() {
        return NetworkFault.latency("redis.latency-ms", "redis");
    }

    @Bean
    NetworkFault stripeLatency() {
        return NetworkFault.latency("stripe.latency-ms", "stripe");
    }

    @Bean
    NetworkFault bankLatency() {
        return NetworkFault.latency("bank.latency-ms", "bank");
    }
}
