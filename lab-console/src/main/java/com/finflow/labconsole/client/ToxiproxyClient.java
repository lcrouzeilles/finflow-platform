package com.finflow.labconsole.client;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/** Toxiproxy's HTTP API: one named toxic per network breakpoint. */
@Component
public class ToxiproxyClient {

    private final RestClient toxiproxy;

    public ToxiproxyClient(@Qualifier("toxiproxyRestClient") RestClient toxiproxy) {
        this.toxiproxy = toxiproxy;
    }

    /** The toxic's attributes, or empty when the proxy has no toxic of that name. */
    public Optional<JsonNode> toxic(String proxy, String name) {
        JsonNode toxics = toxiproxy.get().uri("/proxies/{proxy}/toxics", proxy).retrieve().body(JsonNode.class);
        if (toxics == null) {
            return Optional.empty();
        }
        for (JsonNode toxic : toxics) {
            if (name.equals(toxic.path("name").asString())) {
                return Optional.of(toxic.path("attributes"));
            }
        }
        return Optional.empty();
    }

    /** Creates the toxic, or updates its attributes when it exists. */
    public void upsertToxic(String proxy, String name, String type, String stream, Map<String, Object> attributes) {
        if (toxic(proxy, name).isPresent()) {
            toxiproxy.post().uri("/proxies/{proxy}/toxics/{name}", proxy, name)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("attributes", attributes))
                    .retrieve().toBodilessEntity();
            return;
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", name);
        body.put("type", type);
        body.put("stream", stream);
        body.put("toxicity", 1.0);
        body.put("attributes", attributes);
        toxiproxy.post().uri("/proxies/{proxy}/toxics", proxy)
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve().toBodilessEntity();
    }

    public void removeToxic(String proxy, String name) {
        try {
            toxiproxy.delete().uri("/proxies/{proxy}/toxics/{name}", proxy, name).retrieve().toBodilessEntity();
        } catch (HttpClientErrorException.NotFound ignored) {
            // already gone
        }
    }

    /** Removes every toxic and re-enables every proxy. */
    public void reset() {
        toxiproxy.post().uri("/reset").retrieve().toBodilessEntity();
    }
}
