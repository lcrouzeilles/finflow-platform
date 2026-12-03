package com.finflow.labconsole.client;

import com.finflow.labconsole.config.LabConsoleProperties;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.MissingNode;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * The public FinFlow API through the gateway, called the way a real client
 * would: JWT of the lab user, Idempotency-Key headers, and money that only
 * enters through a deposit confirmed by a signed Stripe webhook.
 */
@Component
public class FinflowApiClient {

    private final RestClient gateway;
    private final RestClient impatientGateway;
    private final TokenProvider tokens;
    private final ObjectMapper objectMapper;
    private final String stripeWebhookSecret;

    public FinflowApiClient(
            @Qualifier("gatewayRestClient") RestClient gateway,
            @Qualifier("impatientGatewayRestClient") RestClient impatientGateway,
            TokenProvider tokens,
            ObjectMapper objectMapper,
            LabConsoleProperties properties
    ) {
        this.gateway = gateway;
        this.impatientGateway = impatientGateway;
        this.tokens = tokens;
        this.objectMapper = objectMapper;
        this.stripeWebhookSecret = properties.stripeWebhookSecret();
    }

    // ---------------------------------------------------------------
    // Generic call
    // ---------------------------------------------------------------

    /**
     * Calls the API as the lab user. {@code headers} may be empty; a null
     * body sends none.
     */
    public ApiCall call(HttpMethod method, String path, Object body, Map<String, String> headers) {
        return exchange(gateway, method, path, body, headers, true);
    }

    private ApiCall exchange(HttpMethod method, String path, Object body, Map<String, String> headers,
                             boolean authenticated) {
        return exchange(gateway, method, path, body, headers, authenticated);
    }

    private ApiCall exchange(RestClient client, HttpMethod method, String path, Object body,
                             Map<String, String> headers, boolean authenticated) {
        long start = System.nanoTime();
        try {
            RestClient.RequestBodySpec request = client.method(method)
                    .uri(path)
                    .headers(h -> {
                        if (authenticated) {
                            h.setBearerAuth(tokens.token(TokenProvider.Who.USER));
                        }
                        headers.forEach(h::set);
                    });
            if (body != null) {
                request.contentType(MediaType.APPLICATION_JSON);
                if (body instanceof String raw) {
                    request.body(raw);
                } else {
                    request.body(body);
                }
            }
            return request.exchange((req, res) -> {
                byte[] bytes = res.getBody().readAllBytes();
                JsonNode json = bytes.length == 0 ? MissingNode.getInstance() : parse(bytes);
                return new ApiCall(res.getStatusCode().value(), json, elapsed(start), null);
            });
        } catch (RuntimeException e) {
            return ApiCall.failed(rootMessage(e), elapsed(start));
        }
    }

    private JsonNode parse(byte[] bytes) {
        try {
            return objectMapper.readTree(bytes);
        } catch (RuntimeException e) {
            return MissingNode.getInstance();
        }
    }

    // ---------------------------------------------------------------
    // Business operations
    // ---------------------------------------------------------------

    public ApiCall createAccount() {
        return call(HttpMethod.POST, "/accounts", Map.of("currency", "USD"), Map.of());
    }

    public ApiCall account(UUID accountId) {
        return call(HttpMethod.GET, "/accounts/" + accountId, null, Map.of());
    }

    /** Current balance, or null when the account could not be read. */
    public BigDecimal balance(UUID accountId) {
        ApiCall call = account(accountId);
        return call.is2xx() ? call.body().path("balance").decimalValue() : null;
    }

    public ApiCall transfer(UUID source, UUID destination, BigDecimal amount, String idempotencyKey) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("sourceAccountId", source);
        body.put("destinationAccountId", destination);
        body.put("amount", amount);
        return call(HttpMethod.POST, "/transfers", body, Map.of("Idempotency-Key", idempotencyKey));
    }

    public ApiCall withdraw(UUID accountId, BigDecimal amount, String idempotencyKey) {
        return call(HttpMethod.POST, "/accounts/" + accountId + "/withdrawals", Map.of("amount", amount),
                Map.of("Idempotency-Key", idempotencyKey));
    }

    /** A withdrawal from a client that gives up after 1 second (case 4). */
    public ApiCall withdrawImpatiently(UUID accountId, BigDecimal amount, String idempotencyKey) {
        return exchange(impatientGateway, HttpMethod.POST, "/accounts/" + accountId + "/withdrawals",
                Map.of("amount", amount), Map.of("Idempotency-Key", idempotencyKey), true);
    }

    /** Starts a transfer to another bank (202 Accepted; the saga runs asynchronously). */
    public ApiCall startExternalTransfer(UUID sourceAccountId, BigDecimal amount, String beneficiaryAccount,
                                         String idempotencyKey) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("sourceAccountId", sourceAccountId);
        body.put("amount", amount);
        body.put("beneficiaryBank", "Banco Lab");
        body.put("beneficiaryAccount", beneficiaryAccount);
        return call(HttpMethod.POST, "/external-transfers", body, Map.of("Idempotency-Key", idempotencyKey));
    }

    public ApiCall externalTransfer(UUID id) {
        return call(HttpMethod.GET, "/external-transfers/" + id, null, Map.of());
    }

    public ApiCall requestDeposit(UUID accountId, BigDecimal amount, String idempotencyKey) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("accountId", accountId);
        body.put("amount", amount);
        body.put("currency", "USD");
        return call(HttpMethod.POST, "/deposits", body, Map.of("Idempotency-Key", idempotencyKey));
    }

    /**
     * Funds an account through the real path: a deposit, then the signed
     * {@code checkout.session.completed} webhook the fake Stripe would send.
     * Returns the webhook call (the deposit call when that failed).
     */
    public ApiCall fund(UUID accountId, BigDecimal amount) {
        ApiCall deposit = requestDeposit(accountId, amount, "lab-dep-" + UUID.randomUUID());
        if (!deposit.is2xx()) {
            return deposit;
        }
        String checkoutUrl = deposit.text("checkoutUrl");
        String sessionId = checkoutUrl.substring(checkoutUrl.lastIndexOf('/') + 1);
        String depositId = deposit.text("depositId");
        long minor = amount.setScale(2, RoundingMode.HALF_UP).movePointRight(2).longValueExact();
        return stripeWebhook(paidSessionEvent("evt_lab_" + UUID.randomUUID(), sessionId, depositId, minor));
    }

    /** Sends a Stripe webhook payload with a valid Stripe-Signature header. */
    public ApiCall stripeWebhook(String payload) {
        long timestamp = Instant.now().getEpochSecond();
        String signature = "t=" + timestamp + ",v1=" + hmacSha256Hex(stripeWebhookSecret, timestamp + "." + payload);
        return exchange(HttpMethod.POST, "/webhooks/stripe", payload, Map.of("Stripe-Signature", signature), false);
    }

    /** Calls a public (unauthenticated) endpoint, such as a webhook. */
    public ApiCall callAnonymous(HttpMethod method, String path, String body, Map<String, String> headers) {
        return exchange(method, path, body, headers, false);
    }

    static String paidSessionEvent(String eventId, String sessionId, String depositId, long amountMinor) {
        return """
                {"id":"%s","object":"event","api_version":"2026-10-28.endive","created":%d,"livemode":false,\
                "pending_webhooks":1,"type":"checkout.session.completed","data":{"object":{"id":"%s",\
                "object":"checkout.session","amount_total":%d,"currency":"usd","client_reference_id":"%s",\
                "metadata":{"depositId":"%s"},"mode":"payment","payment_intent":"pi_%s","payment_status":"paid",\
                "status":"complete"}}}"""
                .formatted(eventId, Instant.now().getEpochSecond(), sessionId, amountMinor, depositId,
                        depositId, sessionId);
    }

    public static String hmacSha256Hex(String secret, String message) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(message.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("HMAC-SHA256 unavailable", e);
        }
    }

    private static long elapsed(long start) {
        return (System.nanoTime() - start) / 1_000_000;
    }

    private static String rootMessage(Throwable e) {
        Throwable root = e;
        while (root.getCause() != null) {
            root = root.getCause();
        }
        String message = root.getMessage();
        return root.getClass().getSimpleName() + (message == null ? "" : ": " + message);
    }
}
