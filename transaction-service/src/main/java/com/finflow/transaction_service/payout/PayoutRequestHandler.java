package com.finflow.transaction_service.payout;

import com.finflow.transaction_service.event.PayoutRequestedEvent;
import com.finflow.transaction_service.event.ProcessedKafkaEvent;
import com.finflow.transaction_service.event.ProcessedKafkaEventRepository;
import com.finflow.transaction_service.payout.bank.ExternalBankClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;

/**
 * The payout service: executes a payout command at most once per command,
 * although Kafka may deliver it several times.
 *
 * <ol>
 *   <li>Already processed (its event id is claimed)? Ignore it.</li>
 *   <li>Ask the bank. The call is outside any database transaction (no
 *       connection is held while the bank thinks) and idempotent at the
 *       bank, so a redelivery after a crash here cannot pay twice.</li>
 *   <li>In one transaction: claim the event id and record the bank's
 *       decision on the saga.</li>
 * </ol>
 * A bank failure without decision propagates, so Kafka redelivers.
 */
@Service
public class PayoutRequestHandler {

    public static final String CONSUMER = "finflow-payout-service";

    private static final Logger log = LoggerFactory.getLogger(PayoutRequestHandler.class);

    private final ProcessedKafkaEventRepository processedEvents;
    private final ExternalBankClient bank;
    private final ExternalTransferService transfers;
    private final TransactionTemplate transactionTemplate;

    public PayoutRequestHandler(
            ProcessedKafkaEventRepository processedEvents,
            ExternalBankClient bank,
            ExternalTransferService transfers,
            PlatformTransactionManager transactionManager
    ) {
        this.processedEvents = processedEvents;
        this.bank = bank;
        this.transfers = transfers;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    /** Returns {@code false} when the command had already been processed. */
    public boolean handle(PayoutRequestedEvent command) {
        if (processedEvents.existsById(new ProcessedKafkaEvent.Key(CONSUMER, command.eventId()))) {
            log.info("Payout command {} already processed; ignoring redelivery", command.eventId());
            return false;
        }

        BankPayoutResult result = bank.requestPayout(command);

        Boolean applied = transactionTemplate.execute(status -> {
            if (processedEvents.insertIfAbsent(CONSUMER, command.eventId(), Instant.now()) == 0) {
                return false;
            }
            transfers.payoutResult(command.externalTransferId(), result);
            return true;
        });
        return Boolean.TRUE.equals(applied);
    }
}
