package com.finflow.transaction_service.payout.webhook;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.UUID;

/**
 * Receives the external bank's payout notifications, the way the guide
 * says a webhook must be received:
 *
 * <ol>
 *   <li>Verify the signature: the endpoint is public, anyone can POST.</li>
 *   <li>Record the event id in the inbox, in the same transaction as the
 *       effect: a redelivery finds its row and does nothing.</li>
 *   <li>Apply it through the saga's state machine, which only accepts
 *       forward transitions: a notification that arrives late or out of
 *       order is acknowledged and ignored.</li>
 * </ol>
 * The bank gets 200 for everything it should stop resending, valid or
 * ignored; 400 only for a signature that cannot be trusted.
 */
@Service
public class BankWebhookService {

    public enum Outcome { APPLIED, IGNORED, DUPLICATE }

    /** A parsed notification. */
    public record BankWebhook(String eventId, String type, UUID payoutId, String reason) {
    }

    private static final Logger log = LoggerFactory.getLogger(BankWebhookService.class);

    private final BankWebhookVerifier verifier;
    private final BankWebhookInbox inbox;
    private final PayoutStatusUpdater updater;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate transactionTemplate;

    public BankWebhookService(
            BankWebhookVerifier verifier,
            BankWebhookInbox inbox,
            PayoutStatusUpdater updater,
            ObjectMapper objectMapper,
            PlatformTransactionManager transactionManager
    ) {
        this.verifier = verifier;
        this.inbox = inbox;
        this.updater = updater;
        this.objectMapper = objectMapper;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    public Outcome receive(String rawBody, String signatureHeader) {
        verifier.verify(rawBody, signatureHeader);
        BankWebhook webhook = parse(rawBody);
        Outcome outcome = transactionTemplate.execute(status -> {
            if (!inbox.claim(webhook)) {
                return Outcome.DUPLICATE;
            }
            Outcome applied = updater.apply(webhook) ? Outcome.APPLIED : Outcome.IGNORED;
            inbox.record(webhook, applied);
            return applied;
        });
        log.info("Bank webhook {} ({} for payout {}): {}", webhook.eventId(), webhook.type(), webhook.payoutId(),
                outcome);
        return outcome;
    }

    private BankWebhook parse(String rawBody) {
        JsonNode json;
        try {
            json = objectMapper.readTree(rawBody);
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("Bank webhook body is not JSON");
        }
        String eventId = json.path("eventId").asString("");
        String type = json.path("type").asString("");
        String payoutId = json.path("payoutId").asString("");
        if (eventId.isBlank() || type.isBlank() || payoutId.isBlank()) {
            throw new IllegalArgumentException("Bank webhook needs eventId, type and payoutId");
        }
        try {
            return new BankWebhook(eventId, type, UUID.fromString(payoutId), json.path("reason").asString(null));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Bank webhook payoutId is not a UUID");
        }
    }
}
