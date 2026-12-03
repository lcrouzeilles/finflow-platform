package com.finflow.labconsole.pulse;

import com.finflow.labconsole.client.PrometheusClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.OptionalDouble;

/**
 * A few live numbers for the console pages, so the effect of a switch is
 * visible next to it without opening Grafana.
 */
@RestController
public class PulseController {

    static final Map<String, String> QUERIES = new LinkedHashMap<>();

    static {
        String http = "http_server_requests_seconds_count{job=\"transaction-service\", uri!~\"/actuator.*|/lab.*\"}";
        QUERIES.put("requestsPerSecond", "sum(rate(" + http + "[1m]))");
        QUERIES.put("p95Seconds", "histogram_quantile(0.95, sum by (le) (rate("
                + "http_server_requests_seconds_bucket{job=\"transaction-service\", uri!~\"/actuator.*|/lab.*\"}[1m])))");
        QUERIES.put("errorRatio", "sum(rate(http_server_requests_seconds_count{job=\"transaction-service\", "
                + "uri!~\"/actuator.*|/lab.*\", status=~\"5..\"}[1m])) / sum(rate(" + http + "[1m]))");
        QUERIES.put("connectionsWaiting", "max(hikaricp_connections_pending{job=\"transaction-service\"})");
        QUERIES.put("outboxPending", "max(finflow_outbox_pending)");
        QUERIES.put("consumerLag", "sum(kafka_consumergroup_lag)");
        QUERIES.put("breakpointsOn", "sum(max by (breakpoint) (finflow_lab_breakpoint_active)) or vector(0)");
        QUERIES.put("firingAlerts", "count(ALERTS{alertstate=\"firing\"}) or vector(0)");
    }

    private final PrometheusClient prometheus;

    public PulseController(PrometheusClient prometheus) {
        this.prometheus = prometheus;
    }

    /** Each value, or null when Prometheus has none (no traffic yet, stack starting). */
    @GetMapping("/api/pulse")
    public Map<String, Double> pulse() {
        Map<String, Double> values = new LinkedHashMap<>();
        QUERIES.forEach((name, query) -> {
            OptionalDouble value;
            try {
                value = prometheus.scalar(query);
            } catch (RuntimeException e) {
                value = OptionalDouble.empty();
            }
            values.put(name, value.isPresent() ? value.getAsDouble() : null);
        });
        return values;
    }
}
