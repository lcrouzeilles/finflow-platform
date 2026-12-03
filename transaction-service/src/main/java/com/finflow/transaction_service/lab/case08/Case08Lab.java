package com.finflow.transaction_service.lab.case08;

import com.finflow.transaction_service.lab.LabBreakpoint;
import com.finflow.transaction_service.lab.LabBreakpoints;
import com.finflow.transaction_service.lab.LabInvariant;
import com.finflow.transaction_service.lab.LabOnly;
import com.finflow.transaction_service.lab.LabPreset;
import com.finflow.transaction_service.payout.ExternalTransferRepository;
import com.finflow.transaction_service.payout.webhook.BankWebhookInbox;
import com.finflow.transaction_service.payout.webhook.BankWebhookService;
import com.finflow.transaction_service.payout.webhook.BankWebhookVerifier;
import com.finflow.transaction_service.payout.webhook.InvalidBankSignatureException;
import com.finflow.transaction_service.payout.webhook.PayoutStatusUpdater;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.Map;

/**
 * Case 8 (webhooks): the bank's notifications cannot be believed blindly.
 *
 * <ul>
 *   <li>{@code webhook.no-signature}: a notification is accepted whether or
 *       not its signature is valid, so anyone can forge one.</li>
 *   <li>{@code webhook.no-inbox}: no record of processed notifications; a
 *       redelivery is processed again.</li>
 *   <li>{@code webhook.last-write-wins}: the notification's status is written
 *       as-is, whatever the saga's current state, so a late "paid" can undo a
 *       return and a repeated "returned" compensates again.</li>
 * </ul>
 */
@LabOnly
@Configuration
public class Case08Lab {

    static final String NO_SIGNATURE = "webhook.no-signature";
    static final String NO_INBOX = "webhook.no-inbox";
    static final String LAST_WRITE_WINS = "webhook.last-write-wins";

    private static final Logger log = LoggerFactory.getLogger(Case08Lab.class);

    @Bean
    LabBreakpoint noSignature() {
        return LabBreakpoint.toggle(NO_SIGNATURE, 8,
                "Acepta los avisos del banco sin verificar la firma: cualquiera puede inventar uno.");
    }

    @Bean
    LabBreakpoint noInbox() {
        return LabBreakpoint.toggle(NO_INBOX, 8,
                "No registra los avisos procesados: un aviso reenviado se vuelve a aplicar.");
    }

    @Bean
    LabBreakpoint lastWriteWins() {
        return LabBreakpoint.toggle(LAST_WRITE_WINS, 8,
                "Escribe el estado que trae el aviso sin mirar el actual: uno viejo o repetido puede retroceder la "
                        + "saga o volver a compensarla.");
    }

    @Bean
    LabPreset case8TrustingWebhooks() {
        return new LabPreset("case-8-trusting-webhooks",
                "Avisos sin firma, sin inbox y aplicados tal cual llegan",
                Map.of(NO_SIGNATURE, "on", NO_INBOX, "on", LAST_WRITE_WINS, "on"));
    }

    @Bean
    LabInvariant forgedWebhooksAccepted() {
        return LabInvariant.sql("forged_webhooks_accepted", 8, "Avisos con firma inválida que se aceptaron",
                "SELECT count(*) FROM lab.forged_webhooks");
    }

    @Bean
    LabInvariant statusRegressions() {
        return LabInvariant.sql("status_regressions", 8, "Sagas que un aviso sacó de un estado final",
                "SELECT count(*) FROM lab.status_regressions");
    }

    @Bean
    @Primary
    BankWebhookVerifier labBankWebhookVerifier(
            @Value("${finflow.bank.webhook-secret:}") String secret,
            LabBreakpoints breakpoints,
            JdbcTemplate jdbc
    ) {
        return new BankWebhookVerifier(secret) {
            @Override
            public void verify(String rawBody, String header) {
                try {
                    super.verify(rawBody, header);
                } catch (InvalidBankSignatureException e) {
                    if (!breakpoints.isOn(NO_SIGNATURE)) {
                        throw e;
                    }
                    // BROKEN: an untrusted notification goes through.
                    log.warn("LAB: accepting a bank webhook with an invalid signature ({}): {}",
                            NO_SIGNATURE, e.getMessage());
                    jdbc.update("INSERT INTO lab.forged_webhooks (reason) VALUES (?)", e.getMessage());
                }
            }
        };
    }

    @Bean
    @Primary
    BankWebhookInbox labBankWebhookInbox(JdbcTemplate jdbc, LabBreakpoints breakpoints) {
        return new BankWebhookInbox(jdbc) {
            @Override
            public boolean claim(BankWebhookService.BankWebhook webhook) {
                // BROKEN when on: every delivery counts as the first one.
                return breakpoints.isOn(NO_INBOX) || super.claim(webhook);
            }
        };
    }

    @Bean
    @Primary
    PayoutStatusUpdater labPayoutStatusUpdater(
            ExternalTransferRepository transfers,
            LabBreakpoints breakpoints,
            JdbcTemplate jdbc
    ) {
        return new PayoutStatusUpdater(transfers) {
            @Override
            public boolean apply(BankWebhookService.BankWebhook webhook) {
                if (!breakpoints.isOn(LAST_WRITE_WINS)) {
                    return super.apply(webhook);
                }
                String target = switch (webhook.type()) {
                    case "payout.paid" -> "COMPLETED";
                    case "payout.returned" -> "COMPENSATING";
                    default -> null;
                };
                if (target == null) {
                    return false;
                }
                // BROKEN: whatever the saga is, it becomes what the notification says.
                List<String> previous = jdbc.queryForList(
                        "SELECT state FROM external_transfers WHERE id = ? FOR UPDATE", String.class, webhook.payoutId());
                if (previous.isEmpty()) {
                    return false;
                }
                String from = previous.getFirst();
                jdbc.update("UPDATE external_transfers SET state = ?, next_attempt_at = now(), updated_at = now(), "
                        + "failure_reason = coalesce(?, failure_reason) WHERE id = ?",
                        target, webhook.reason(), webhook.payoutId());
                if (List.of("COMPLETED", "FAILED").contains(from) && !from.equals(target)) {
                    jdbc.update("INSERT INTO lab.status_regressions (external_transfer_id, from_state, to_state) "
                            + "VALUES (?, ?, ?)", webhook.payoutId(), from, target);
                }
                return true;
            }
        };
    }
}
