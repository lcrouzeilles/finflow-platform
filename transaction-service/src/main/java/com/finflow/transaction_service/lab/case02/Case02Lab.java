package com.finflow.transaction_service.lab.case02;

import com.finflow.transaction_service.event.ProcessedKafkaEventRepository;
import com.finflow.transaction_service.lab.LabBreakpoint;
import com.finflow.transaction_service.lab.LabBreakpoints;
import com.finflow.transaction_service.lab.LabInvariant;
import com.finflow.transaction_service.lab.LabOnly;
import com.finflow.transaction_service.lab.LabPreset;
import com.finflow.transaction_service.payout.ExternalTransferService;
import com.finflow.transaction_service.payout.PayoutRequestHandler;
import com.finflow.transaction_service.payout.bank.ExternalBankClient;
import com.finflow.transaction_service.payout.bank.HttpExternalBankClient;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

import java.util.Map;

/**
 * Case 2 (duplicate messages): the payout consumer gets the same command
 * twice.
 *
 * <ul>
 *   <li>{@code consumer.no-dedup}: the consumer is not idempotent. It does
 *       not record processed commands, and it sends the bank a new key on
 *       every attempt, so the bank cannot recognise the repeat either.</li>
 *   <li>{@code consumer.crash-before-ack}: the consumer does its work and
 *       crashes before acknowledging, once per command, so Kafka redelivers
 *       it.</li>
 *   <li>{@code consumer.no-dlq}: a command the bank keeps failing is retried
 *       forever in place, blocking every command behind it on the partition,
 *       instead of going to the dead letter topic.</li>
 * </ul>
 */
@LabOnly
@Configuration
public class Case02Lab {

    static final String NO_DEDUP = "consumer.no-dedup";
    static final String CRASH_BEFORE_ACK = "consumer.crash-before-ack";
    static final String NO_DLQ = "consumer.no-dlq";

    @Bean
    LabBreakpoint noDedup() {
        return LabBreakpoint.toggle(NO_DEDUP, 2,
                "El consumidor de pagos no registra los mensajes procesados y manda al banco una clave nueva en "
                        + "cada intento.");
    }

    @Bean
    LabBreakpoint crashBeforeAck() {
        return LabBreakpoint.toggle(CRASH_BEFORE_ACK, 2,
                "El consumidor procesa el pago y se cae antes del ack (una vez por mensaje): Kafka lo reentrega.");
    }

    @Bean
    LabBreakpoint noDlq() {
        return LabBreakpoint.toggle(NO_DLQ, 2,
                "Un mensaje que siempre falla se reintenta para siempre en su lugar y bloquea la partición, en vez "
                        + "de ir a la dead letter queue.");
    }

    @Bean
    LabPreset case2Duplicates() {
        return new LabPreset("case-2-duplicates", "Reentregas a un consumidor no idempotente: pagos dobles",
                Map.of(NO_DEDUP, "on", CRASH_BEFORE_ACK, "on"));
    }

    @Bean
    LabPreset case2CrashButIdempotent() {
        return new LabPreset("case-2-crash-but-idempotent",
                "Reentregas a un consumidor idempotente: se descartan",
                Map.of(CRASH_BEFORE_ACK, "on"));
    }

    @Bean
    LabPreset case2PoisonBlocks() {
        return new LabPreset("case-2-poison-blocks", "Sin dead letter queue: un mensaje venenoso bloquea la partición",
                Map.of(NO_DLQ, "on"));
    }

    /** External transfers the bank paid under more than one idempotency key: paid more than once. */
    @Bean
    LabInvariant duplicatePayouts() {
        return LabInvariant.sql("duplicate_payouts", 2, "Pagos que el banco ejecutó más de una vez", """
                SELECT count(*) FROM (
                    SELECT external_transfer_id FROM lab.bank_payouts
                     GROUP BY external_transfer_id HAVING count(DISTINCT idempotency_key) > 1
                ) p
                """);
    }

    @Bean
    @Primary
    ExternalBankClient labBankClient(HttpExternalBankClient production, LabBreakpoints breakpoints, JdbcTemplate jdbc) {
        return new LabBankClient(production, breakpoints, jdbc);
    }

    @Bean
    @Primary
    PayoutRequestHandler labPayoutRequestHandler(
            ProcessedKafkaEventRepository processedEvents,
            ExternalBankClient bank,
            ExternalTransferService transfers,
            PlatformTransactionManager transactionManager,
            LabBreakpoints breakpoints
    ) {
        return new LabPayoutRequestHandler(processedEvents, bank, transfers, transactionManager, breakpoints);
    }
}
