package com.finflow.transaction_service.payout.webhook;

import com.finflow.transaction_service.payout.ExternalTransfer;
import com.finflow.transaction_service.payout.ExternalTransferRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Applies a bank notification through the saga's state machine. Only
 * forward transitions are accepted:
 *
 * <ul>
 *   <li>{@code payout.paid}: PAYOUT_REQUESTED -> COMPLETED.</li>
 *   <li>{@code payout.returned}: COMPLETED -> COMPENSATING (the orchestrator
 *       then refunds).</li>
 * </ul>
 * Anything else (a paid after a return, a second return, an unknown type)
 * is ignored, so the order notifications arrive in cannot rewind a saga.
 */
@Component
public class PayoutStatusUpdater {

    private static final Logger log = LoggerFactory.getLogger(PayoutStatusUpdater.class);

    private final ExternalTransferRepository transfers;

    public PayoutStatusUpdater(ExternalTransferRepository transfers) {
        this.transfers = transfers;
    }

    /** Returns whether the notification changed the saga. Runs in the caller's transaction. */
    public boolean apply(BankWebhookService.BankWebhook webhook) {
        ExternalTransfer transfer = transfers.findByIdForUpdate(webhook.payoutId()).orElse(null);
        if (transfer == null) {
            log.warn("Bank webhook {} for unknown payout {}", webhook.eventId(), webhook.payoutId());
            return false;
        }
        boolean applied = switch (webhook.type()) {
            case "payout.paid" -> transfer.paid(null);
            case "payout.returned" -> transfer.returned(webhook.reason());
            default -> false;
        };
        if (!applied) {
            log.info("Bank webhook {} ({}) ignored: payout {} is {}", webhook.eventId(), webhook.type(),
                    webhook.payoutId(), transfer.getState());
        }
        return applied;
    }
}
