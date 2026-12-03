package com.finflow.labconsole.client;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Loki and Tempo, read the way someone answering "where did transfer X
 * go?" would: search the logs for the id, find the trace that carries it.
 */
@Component
public class ObservabilityClient {

    private final RestClient loki;
    private final RestClient tempo;

    public ObservabilityClient(
            @Qualifier("lokiRestClient") RestClient loki,
            @Qualifier("tempoRestClient") RestClient tempo
    ) {
        this.loki = loki;
        this.tempo = tempo;
    }

    /** One log line and the labels/metadata of its stream. */
    public record LogLine(Map<String, String> labels, String line) {
    }

    /** Log lines of the last 15 minutes containing {@code text}, from any service. */
    public List<LogLine> logsContaining(String text) {
        long end = Instant.now().toEpochMilli() * 1_000_000;
        long start = Instant.now().minusSeconds(900).toEpochMilli() * 1_000_000;
        JsonNode response = loki.get()
                .uri(uri -> uri.path("/loki/api/v1/query_range")
                        .queryParam("query", "{q}")
                        .queryParam("start", start)
                        .queryParam("end", end)
                        .queryParam("limit", 500)
                        .build("{service=~\".+\"} |= \"" + text + "\""))
                .retrieve()
                .body(JsonNode.class);
        List<LogLine> lines = new ArrayList<>();
        if (response == null) {
            return lines;
        }
        for (JsonNode stream : response.path("data").path("result")) {
            Map<String, String> labels = new LinkedHashMap<>();
            stream.path("stream").properties().forEach(e -> labels.put(e.getKey(), e.getValue().asString()));
            for (JsonNode value : stream.path("values")) {
                lines.add(new LogLine(labels, value.get(1).asString()));
            }
        }
        return lines;
    }

    /** The id of a trace with a span tagged {@code attribute = value}, if Tempo has one. */
    public Optional<String> traceWithAttribute(String attribute, String value) {
        JsonNode response = tempo.get()
                .uri(uri -> uri.path("/api/search")
                        .queryParam("q", "{q}")
                        .queryParam("limit", 5)
                        .queryParam("start", Instant.now().minusSeconds(900).getEpochSecond())
                        .queryParam("end", Instant.now().getEpochSecond())
                        .build("{ span." + attribute + " = \"" + value + "\" }"))
                .retrieve()
                .body(JsonNode.class);
        if (response == null || response.path("traces").isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(response.path("traces").get(0).path("traceID").asString());
    }

    /** "service: span name" of every span in the trace. */
    public List<String> spansOf(String traceId) {
        JsonNode trace = tempo.get().uri("/api/traces/{id}", traceId).retrieve().body(JsonNode.class);
        List<String> spans = new ArrayList<>();
        if (trace == null) {
            return spans;
        }
        JsonNode batches = trace.has("batches") ? trace.path("batches") : trace.path("resourceSpans");
        for (JsonNode batch : batches) {
            String service = "?";
            for (JsonNode attribute : batch.path("resource").path("attributes")) {
                if ("service.name".equals(attribute.path("key").asString())) {
                    service = attribute.path("value").path("stringValue").asString();
                }
            }
            JsonNode scopes = batch.has("scopeSpans") ? batch.path("scopeSpans") : batch.path("instrumentationLibrarySpans");
            for (JsonNode scope : scopes) {
                for (JsonNode span : scope.path("spans")) {
                    spans.add(service + ": " + span.path("name").asString());
                }
            }
        }
        return spans;
    }
}
