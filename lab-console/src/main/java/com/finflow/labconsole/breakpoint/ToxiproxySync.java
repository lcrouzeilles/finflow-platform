package com.finflow.labconsole.breakpoint;

import com.finflow.labconsole.client.ToxiproxyClient;
import com.finflow.labconsole.client.TransactionServiceLabClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Keeps Toxiproxy in line with the network breakpoints. The service owns
 * the values (so presets, resets and other consoles all count); every two
 * seconds, and right after the console changes one, each fault's toxic is
 * created, updated or removed to match.
 */
@Component
public class ToxiproxySync {

    private static final Logger log = LoggerFactory.getLogger(ToxiproxySync.class);

    private final List<NetworkFault> faults;
    private final TransactionServiceLabClient lab;
    private final ToxiproxyClient toxiproxy;
    private volatile String lastError;

    public ToxiproxySync(List<NetworkFault> faults, TransactionServiceLabClient lab, ToxiproxyClient toxiproxy) {
        this.faults = faults;
        this.lab = lab;
        this.toxiproxy = toxiproxy;
    }

    @Scheduled(initialDelay = 5000, fixedDelay = 2000)
    public void scheduledSync() {
        try {
            sync(lab.breakpoints());
            lastError = null;
        } catch (RuntimeException e) {
            // Logged once per distinct error: the stack may still be starting.
            if (!Objects.equals(lastError, e.getMessage())) {
                log.warn("Toxiproxy sync failed: {}", e.getMessage());
                lastError = e.getMessage();
            }
        }
    }

    /** Applies the given breakpoint states (the service's /lab/breakpoints). */
    public void sync(JsonNode breakpoints) {
        Map<String, String> values = new HashMap<>();
        for (JsonNode breakpoint : breakpoints) {
            values.put(breakpoint.path("id").asString(), breakpoint.path("value").asString());
        }
        for (NetworkFault fault : faults) {
            String value = values.get(fault.breakpoint());
            if (value == null) {
                continue;
            }
            Map<String, Object> desired = fault.attributes().apply(value);
            Optional<JsonNode> current = toxiproxy.toxic(fault.proxy(), fault.toxic());
            if (desired == null) {
                if (current.isPresent()) {
                    toxiproxy.removeToxic(fault.proxy(), fault.toxic());
                    log.info("Removed toxic {} from {}", fault.toxic(), fault.proxy());
                }
            } else if (current.isEmpty() || !matches(current.get(), desired)) {
                toxiproxy.upsertToxic(fault.proxy(), fault.toxic(), fault.type(), fault.stream(), desired);
                log.info("Toxic {} on {} set to {}", fault.toxic(), fault.proxy(), desired);
            }
        }
    }

    private static boolean matches(JsonNode current, Map<String, Object> desired) {
        return desired.entrySet().stream()
                .allMatch(e -> current.path(e.getKey()).asString().equals(String.valueOf(e.getValue())));
    }
}
