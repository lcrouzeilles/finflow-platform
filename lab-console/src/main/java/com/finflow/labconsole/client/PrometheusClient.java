package com.finflow.labconsole.client;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;

import java.util.OptionalDouble;

/** Instant queries against Prometheus, for the console's live numbers. */
@Component
public class PrometheusClient {

    private final RestClient prometheus;

    public PrometheusClient(@Qualifier("prometheusRestClient") RestClient prometheus) {
        this.prometheus = prometheus;
    }

    /** The first sample of an instant query; empty when there is none. */
    public OptionalDouble scalar(String query) {
        JsonNode response = prometheus.get()
                .uri(uri -> uri.path("/api/v1/query").queryParam("query", "{q}").build(query))
                .retrieve()
                .body(JsonNode.class);
        if (response == null) {
            return OptionalDouble.empty();
        }
        JsonNode result = response.path("data").path("result");
        if (!result.isArray() || result.isEmpty()) {
            return OptionalDouble.empty();
        }
        String value = result.get(0).path("value").get(1).asString();
        try {
            double number = Double.parseDouble(value);
            return Double.isNaN(number) ? OptionalDouble.empty() : OptionalDouble.of(number);
        } catch (NumberFormatException e) {
            return OptionalDouble.empty();
        }
    }
}
