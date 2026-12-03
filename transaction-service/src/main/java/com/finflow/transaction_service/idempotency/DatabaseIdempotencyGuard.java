package com.finflow.transaction_service.idempotency;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * Production idempotency, in the {@code idempotency_keys} table:
 *
 * <ol>
 *   <li>Claim the key: {@code INSERT ... ON CONFLICT DO NOTHING}. Two
 *       concurrent requests race on the primary key and only one wins.</li>
 *   <li>Winner: run the operation, then store its response (COMPLETED).
 *       If the operation fails, release the claim so the client can retry
 *       (the failure was a 4xx or 5xx, nothing to replay).</li>
 *   <li>Loser or retry: same body and COMPLETED replays the stored
 *       response with {@code Idempotent-Replayed: true}; still IN_PROGRESS
 *       answers 409; another body answers 422.</li>
 * </ol>
 *
 * <p>A claim left IN_PROGRESS by a crash is taken over after
 * {@value #ABANDONED_AFTER_SECONDS}s. If the crashed request had committed,
 * the operation finds its own ledger entry by the same key and replays it,
 * so the takeover never moves money twice.
 */
@Component
public class DatabaseIdempotencyGuard implements IdempotencyGuard {

    public static final String REPLAYED_HEADER = "Idempotent-Replayed";
    static final long ABANDONED_AFTER_SECONDS = 60;

    private static final Logger log = LoggerFactory.getLogger(DatabaseIdempotencyGuard.class);

    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper;

    public DatabaseIdempotencyGuard(JdbcTemplate jdbc, ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
    }

    @Override
    public ResponseEntity<?> execute(IdempotentRequest request, Function<String, ResponseEntity<?>> operation) {
        if (!claim(request)) {
            ResponseEntity<?> settled = settled(request);
            if (settled != null) {
                return settled;
            }
        }
        ResponseEntity<?> response;
        try {
            response = operation.apply(request.key());
        } catch (RuntimeException e) {
            release(request);
            throw e;
        }
        complete(request, response);
        return response;
    }

    private boolean claim(IdempotentRequest request) {
        return jdbc.update("""
                INSERT INTO idempotency_keys
                    (owner_id, idempotency_key, request_hash, status, created_at, updated_at)
                VALUES (?, ?, ?, 'IN_PROGRESS', now(), now())
                ON CONFLICT (owner_id, idempotency_key) DO NOTHING
                """, request.ownerId(), request.key(), request.fingerprint()) == 1;
    }

    /**
     * The answer for a key that was already claimed, or null when an
     * abandoned claim was taken over and the operation must run.
     */
    private ResponseEntity<?> settled(IdempotentRequest request) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT request_hash, status, response_status, response_body,
                       updated_at < now() - make_interval(secs => ?) AS abandoned
                  FROM idempotency_keys
                 WHERE owner_id = ? AND idempotency_key = ?
                """, ABANDONED_AFTER_SECONDS, request.ownerId(), request.key());
        if (rows.isEmpty()) {
            // Released between our insert attempt and this read: claim again.
            if (claim(request)) {
                return null;
            }
            throw new IdempotencyRequestInProgressException();
        }
        Map<String, Object> row = rows.getFirst();
        if (!request.fingerprint().equals(row.get("request_hash"))) {
            throw new IdempotencyKeyMismatchException();
        }
        if ("COMPLETED".equals(row.get("status"))) {
            Object body = row.get("response_body") == null ? null
                    : objectMapper.readTree((String) row.get("response_body"));
            return ResponseEntity.status((Integer) row.get("response_status"))
                    .header(REPLAYED_HEADER, "true")
                    .body(body);
        }
        if (Boolean.TRUE.equals(row.get("abandoned")) && takeOver(request)) {
            log.warn("Taking over abandoned idempotency claim for owner {}", request.ownerId());
            return null;
        }
        throw new IdempotencyRequestInProgressException();
    }

    private boolean takeOver(IdempotentRequest request) {
        return jdbc.update("""
                UPDATE idempotency_keys SET updated_at = now()
                 WHERE owner_id = ? AND idempotency_key = ? AND status = 'IN_PROGRESS'
                   AND updated_at < now() - make_interval(secs => ?)
                """, request.ownerId(), request.key(), ABANDONED_AFTER_SECONDS) == 1;
    }

    private void complete(IdempotentRequest request, ResponseEntity<?> response) {
        String body = response.getBody() == null ? null : objectMapper.writeValueAsString(response.getBody());
        jdbc.update("""
                UPDATE idempotency_keys
                   SET status = 'COMPLETED', response_status = ?, response_body = ?, updated_at = now()
                 WHERE owner_id = ? AND idempotency_key = ?
                """, response.getStatusCode().value(), body, request.ownerId(), request.key());
    }

    private void release(IdempotentRequest request) {
        jdbc.update("DELETE FROM idempotency_keys WHERE owner_id = ? AND idempotency_key = ? AND status = 'IN_PROGRESS'",
                request.ownerId(), request.key());
    }
}
