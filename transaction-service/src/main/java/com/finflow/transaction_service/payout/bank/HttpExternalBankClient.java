package com.finflow.transaction_service.payout.bank;

import com.finflow.transaction_service.event.PayoutRequestedEvent;
import com.finflow.transaction_service.payout.BankPayoutResult;
import io.micrometer.observation.ObservationRegistry;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * HTTP client of the external bank ({@code POST /payouts}). A 2xx with
 * {@code status=PAID} is a payment, a 422 a rejection; anything else
 * (timeout, connection error, 5xx) is no decision and is thrown as
 * {@link BankUnavailableException} for the caller to retry.
 *
 * <p>Connect and read timeouts are bounded, so a slow bank costs a thread
 * for seconds at most, never indefinitely.
 */
@Component
public class HttpExternalBankClient implements ExternalBankClient {

    private final RestClient client;
    private final ObjectMapper objectMapper;

    public HttpExternalBankClient(
            @Value("${finflow.bank.base-url:http://fake-bank:8080}") String baseUrl,
            @Value("${finflow.bank.connect-timeout:2s}") Duration connectTimeout,
            @Value("${finflow.bank.read-timeout:5s}") Duration readTimeout,
            ObservationRegistry observationRegistry,
            ObjectMapper objectMapper
    ) {
        HttpClient http = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(connectTimeout)
                .build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(readTimeout);
        this.client = RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(factory)
                .observationRegistry(observationRegistry)
                .build();
        this.objectMapper = objectMapper;
    }

    @Override
    public BankPayoutResult requestPayout(PayoutRequestedEvent payout) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("payoutId", payout.externalTransferId());
        body.put("amount", payout.amount());
        body.put("currency", payout.currency());
        body.put("beneficiaryBank", payout.beneficiaryBank());
        body.put("beneficiaryAccount", payout.beneficiaryAccount());
        try {
            return client.post()
                    .uri("/payouts")
                    .header("Idempotency-Key", payout.externalTransferId().toString())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .exchange((request, response) -> {
                        int status = response.getStatusCode().value();
                        byte[] bytes = response.getBody().readAllBytes();
                        JsonNode json = bytes.length == 0 ? objectMapper.createObjectNode() : objectMapper.readTree(bytes);
                        if (status == 422) {
                            return BankPayoutResult.rejected(json.path("reason").asString("rejected by the bank"));
                        }
                        if (status >= 200 && status < 300 && "PAID".equals(json.path("status").asString())) {
                            return BankPayoutResult.paid(json.path("reference").asString(null));
                        }
                        throw new BankUnavailableException("Bank answered " + status + " without a decision", null);
                    });
        } catch (BankUnavailableException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new BankUnavailableException("Bank unreachable: " + e.getMessage(), e);
        }
    }
}
