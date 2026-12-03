package com.finflow.transaction_service.payout.webhook;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.util.HexFormat;

/**
 * Checks the {@code Bank-Signature} header of a bank webhook:
 * {@code t=<unix seconds>,v1=<hex HMAC-SHA256(secret, "<t>.<raw body>")>}.
 * The signature proves the bank sent this exact body; the timestamp,
 * within {@value #TOLERANCE_SECONDS}s, stops a captured request from being
 * replayed later. Comparison is constant-time.
 */
@Component
public class BankWebhookVerifier {

    static final long TOLERANCE_SECONDS = 300;

    private final byte[] secret;
    private final Clock clock;

    @Autowired
    public BankWebhookVerifier(@Value("${finflow.bank.webhook-secret:}") String secret) {
        this(secret, Clock.systemUTC());
    }

    BankWebhookVerifier(String secret, Clock clock) {
        this.secret = secret.getBytes(StandardCharsets.UTF_8);
        this.clock = clock;
    }

    /** @throws InvalidBankSignatureException when the header is missing, stale or wrong */
    public void verify(String rawBody, String header) {
        if (secret.length == 0) {
            throw new InvalidBankSignatureException("bank webhook secret is not configured");
        }
        if (header == null || header.isBlank()) {
            throw new InvalidBankSignatureException("missing Bank-Signature header");
        }
        String timestamp = null;
        String signature = null;
        for (String part : header.split(",")) {
            String[] pair = part.trim().split("=", 2);
            if (pair.length == 2 && pair[0].equals("t")) {
                timestamp = pair[1];
            } else if (pair.length == 2 && pair[0].equals("v1")) {
                signature = pair[1];
            }
        }
        if (timestamp == null || signature == null) {
            throw new InvalidBankSignatureException("malformed Bank-Signature header");
        }
        long sentAt;
        try {
            sentAt = Long.parseLong(timestamp);
        } catch (NumberFormatException e) {
            throw new InvalidBankSignatureException("malformed Bank-Signature timestamp");
        }
        if (Math.abs(clock.instant().getEpochSecond() - sentAt) > TOLERANCE_SECONDS) {
            throw new InvalidBankSignatureException("Bank-Signature timestamp outside the tolerance window");
        }
        byte[] expected = hmac(timestamp + "." + rawBody);
        byte[] given;
        try {
            given = HexFormat.of().parseHex(signature);
        } catch (IllegalArgumentException e) {
            throw new InvalidBankSignatureException("malformed Bank-Signature value");
        }
        if (!MessageDigest.isEqual(expected, given)) {
            throw new InvalidBankSignatureException("Bank-Signature does not match the body");
        }
    }

    private byte[] hmac(String message) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret, "HmacSHA256"));
            return mac.doFinal(message.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new IllegalStateException("HMAC-SHA256 unavailable", e);
        }
    }
}
