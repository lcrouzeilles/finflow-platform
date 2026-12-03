package com.finflow.labconsole.client;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;

import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * The transaction service's /lab control API, called on the internal
 * network as the LAB_ADMIN user. An error status from the service is
 * rethrown with the same status, so the console API mirrors it.
 */
@Component
public class TransactionServiceLabClient {

    private final RestClient service;
    private final TokenProvider tokens;

    public TransactionServiceLabClient(
            @Qualifier("transactionServiceRestClient") RestClient service,
            TokenProvider tokens
    ) {
        this.service = service;
        this.tokens = tokens;
    }

    public JsonNode breakpoints() {
        return get("/lab/breakpoints");
    }

    public JsonNode setBreakpoint(String id, String value) {
        return service.put()
                .uri("/lab/breakpoints/{id}", id)
                .headers(h -> h.setBearerAuth(tokens.token(TokenProvider.Who.LAB_ADMIN)))
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("value", value))
                .retrieve()
                .onStatus(HttpStatusCode::isError, (req, res) -> {
                    throw mirror(res.getStatusCode(), res.getBody().readAllBytes());
                })
                .body(JsonNode.class);
    }

    public JsonNode presets() {
        return get("/lab/presets");
    }

    public JsonNode applyPreset(String name) {
        return post("/lab/presets/" + name);
    }

    public JsonNode reset() {
        return post("/lab/reset");
    }

    public JsonNode invariants(boolean refresh) {
        return get("/lab/invariants?refresh=" + refresh);
    }

    /** Any other lab action a case adds (seed data, index toggles...). */
    public JsonNode post(String path) {
        return service.post()
                .uri(path)
                .headers(h -> h.setBearerAuth(tokens.token(TokenProvider.Who.LAB_ADMIN)))
                .retrieve()
                .onStatus(HttpStatusCode::isError, (req, res) -> {
                    throw mirror(res.getStatusCode(), res.getBody().readAllBytes());
                })
                .body(JsonNode.class);
    }

    /** A POST with a JSON body as LAB_ADMIN (who also holds ADMIN, for operator endpoints). */
    public JsonNode post(String path, Object body) {
        return service.post()
                .uri(path)
                .headers(h -> h.setBearerAuth(tokens.token(TokenProvider.Who.LAB_ADMIN)))
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .onStatus(HttpStatusCode::isError, (req, res) -> {
                    throw mirror(res.getStatusCode(), res.getBody().readAllBytes());
                })
                .body(JsonNode.class);
    }

    public JsonNode get(String path) {
        return service.get()
                .uri(path)
                .headers(h -> h.setBearerAuth(tokens.token(TokenProvider.Who.LAB_ADMIN)))
                .retrieve()
                .onStatus(HttpStatusCode::isError, (req, res) -> {
                    throw mirror(res.getStatusCode(), res.getBody().readAllBytes());
                })
                .body(JsonNode.class);
    }

    private static ResponseStatusException mirror(HttpStatusCode status, byte[] body) {
        return new ResponseStatusException(status, new String(body, StandardCharsets.UTF_8));
    }
}
