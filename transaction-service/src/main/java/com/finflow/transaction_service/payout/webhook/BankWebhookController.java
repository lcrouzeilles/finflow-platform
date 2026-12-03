package com.finflow.transaction_service.payout.webhook;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * The external bank's payout notifications. Public (no JWT): authenticated
 * by the Bank-Signature header over the raw body, so the body is read as a
 * String and verified before it is parsed.
 */
@RestController
@Tag(name = "Webhooks", description = "Notifications from payment providers and banks")
public class BankWebhookController {

    private final BankWebhookService service;

    public BankWebhookController(BankWebhookService service) {
        this.service = service;
    }

    @PostMapping("/webhooks/bank")
    @Operation(summary = "Payout notification from the external bank (signed, idempotent by event id)")
    public Map<String, String> receive(
            @RequestBody String rawBody,
            @RequestHeader(name = "Bank-Signature", required = false) String signature
    ) {
        return Map.of("outcome", service.receive(rawBody, signature).name());
    }
}
