package com.finflow.transaction_service.config;

import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.CommonErrorHandler;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.ExponentialBackOff;

/**
 * What a listener does with a message it cannot process: retry it a few
 * times with exponential backoff (0.5s, 1s, 2s, 4s), then move it to the
 * dead letter topic {@code <topic>.DLT} and carry on with the next one. A
 * message that always fails (a poison message) never blocks its partition.
 *
 * <p>Counted as {@code finflow_kafka_dead_letters_total{topic}}.
 */
@Configuration
public class KafkaErrorHandlingConfig {

    private static final Logger log = LoggerFactory.getLogger(KafkaErrorHandlingConfig.class);

    static final String METRIC_DEAD_LETTERS = "finflow.kafka.dead.letters";

    @Bean
    CommonErrorHandler kafkaErrorHandler(KafkaTemplate<Object, Object> template, MeterRegistry meterRegistry) {
        DeadLetterPublishingRecoverer deadLetters = new DeadLetterPublishingRecoverer(template);
        ExponentialBackOff backOff = new ExponentialBackOff(500, 2.0);
        backOff.setMaxAttempts(4);
        return new DefaultErrorHandler((record, exception) -> {
            meterRegistry.counter(METRIC_DEAD_LETTERS, "topic", record.topic()).increment();
            log.error("Message at {}-{}@{} failed after its retries; moved to {}.DLT: {}",
                    record.topic(), record.partition(), record.offset(), record.topic(), exception.getMessage());
            deadLetters.accept(record, exception);
        }, backOff);
    }
}
