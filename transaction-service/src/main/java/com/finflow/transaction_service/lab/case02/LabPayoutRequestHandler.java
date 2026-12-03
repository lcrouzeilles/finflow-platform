package com.finflow.transaction_service.lab.case02;

import com.finflow.transaction_service.event.PayoutRequestedEvent;
import com.finflow.transaction_service.event.ProcessedKafkaEventRepository;
import com.finflow.transaction_service.lab.LabBreakpoints;
import com.finflow.transaction_service.payout.BankPayoutResult;
import com.finflow.transaction_service.payout.ExternalTransferService;
import com.finflow.transaction_service.payout.PayoutRequestHandler;
import com.finflow.transaction_service.payout.bank.BankUnavailableException;
import com.finflow.transaction_service.payout.bank.ExternalBankClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** The payout handler with case 2's breakpoints (see {@link Case02Lab}). */
class LabPayoutRequestHandler extends PayoutRequestHandler {

    private static final Logger log = LoggerFactory.getLogger(LabPayoutRequestHandler.class);

    private final ExternalBankClient bank;
    private final ExternalTransferService transfers;
    private final TransactionTemplate transactionTemplate;
    private final LabBreakpoints breakpoints;
    private final Set<UUID> crashedOnce = ConcurrentHashMap.newKeySet();

    LabPayoutRequestHandler(
            ProcessedKafkaEventRepository processedEvents,
            ExternalBankClient bank,
            ExternalTransferService transfers,
            PlatformTransactionManager transactionManager,
            LabBreakpoints breakpoints
    ) {
        super(processedEvents, bank, transfers, transactionManager);
        this.bank = bank;
        this.transfers = transfers;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.breakpoints = breakpoints;
    }

    @Override
    public boolean handle(PayoutRequestedEvent command) {
        boolean processed = breakpoints.isOn(Case02Lab.NO_DLQ) ? retryForever(command) : once(command);
        if (breakpoints.isOn(Case02Lab.CRASH_BEFORE_ACK) && crashedOnce.add(command.eventId())) {
            log.warn("LAB: payout command {} processed, crashing before the ack (consumer.crash-before-ack)",
                    command.eventId());
            throw new IllegalStateException("LAB: simulated crash before the ack");
        }
        return processed;
    }

    private boolean once(PayoutRequestedEvent command) {
        if (!breakpoints.isOn(Case02Lab.NO_DEDUP)) {
            return super.handle(command);
        }
        // BROKEN: no record of processed commands; every delivery is acted on.
        BankPayoutResult result = bank.requestPayout(command);
        transactionTemplate.executeWithoutResult(status ->
                transfers.payoutResult(command.externalTransferId(), result));
        return true;
    }

    /** BROKEN: retry a failing command in place, holding up its whole partition. */
    private boolean retryForever(PayoutRequestedEvent command) {
        while (true) {
            try {
                return once(command);
            } catch (BankUnavailableException e) {
                if (!breakpoints.isOn(Case02Lab.NO_DLQ)) {
                    throw e;
                }
                log.warn("LAB: payout command {} failed, retrying in place (consumer.no-dlq): {}",
                        command.eventId(), e.getMessage());
                try {
                    Thread.sleep(2000);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw e;
                }
            }
        }
    }
}
