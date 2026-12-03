package com.finflow.transaction_service.idempotency;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.UUID;

/**
 * One idempotent call: who makes it, with which key, and a fingerprint of
 * what it asks for (method, path and the significant body fields).
 */
public record IdempotentRequest(UUID ownerId, String key, String fingerprint) {

    public static final int MAX_KEY_LENGTH = 100;

    public IdempotentRequest {
        if (ownerId == null) {
            throw new IllegalArgumentException("Authenticated owner ID is required");
        }
        if (key == null || key.isBlank()) {
            throw new IllegalArgumentException("Idempotency-Key header is required");
        }
        if (key.length() > MAX_KEY_LENGTH) {
            throw new IllegalArgumentException("Idempotency-Key must not exceed " + MAX_KEY_LENGTH + " characters");
        }
    }

    /**
     * SHA-256 of the canonical description of the request, e.g.
     * {@code "POST /accounts/{id}/withdrawals amount=30"}. Callers build the
     * description from parsed values (amounts without trailing zeros), so
     * {@code 30.00} and {@code 30} are the same request.
     */
    public static String fingerprint(String canonicalRequest) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(canonicalRequest.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
