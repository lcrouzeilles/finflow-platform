package com.finflow.labconsole.client;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Marks lab actions (breakpoint switched, preset loaded, scenario run) on
 * every lab dashboard: they query org-wide annotations tagged "lab". A
 * failure is logged and ignored; annotations are a convenience.
 */
@Component
public class GrafanaAnnotations {

    private static final Logger log = LoggerFactory.getLogger(GrafanaAnnotations.class);

    private final RestClient grafana;

    public GrafanaAnnotations(@Qualifier("grafanaRestClient") RestClient grafana) {
        this.grafana = grafana;
    }

    public void annotate(String text, String... tags) {
        List<String> allTags = new ArrayList<>(List.of("lab"));
        allTags.addAll(List.of(tags));
        try {
            grafana.post().uri("/api/annotations")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("text", text, "tags", allTags, "time", System.currentTimeMillis()))
                    .retrieve().toBodilessEntity();
        } catch (RuntimeException e) {
            log.debug("Grafana annotation not created: {}", e.getMessage());
        }
    }
}
