package com.finflow.labconsole.breakpoint;

import com.finflow.labconsole.client.GrafanaAnnotations;
import com.finflow.labconsole.client.ToxiproxyClient;
import com.finflow.labconsole.client.TransactionServiceLabClient;
import com.finflow.labconsole.config.LabConsoleProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

import java.util.Map;

/**
 * The console's control API, used by its pages and by the Grafana
 * lab-control dashboard: breakpoints, presets and reset are forwarded to
 * the service, network breakpoints are applied to Toxiproxy at once, and
 * every change is marked on the dashboards.
 */
@RestController
@RequestMapping("/api")
public class BreakpointController {

    private static final Logger log = LoggerFactory.getLogger(BreakpointController.class);

    private final TransactionServiceLabClient lab;
    private final ToxiproxySync toxiproxySync;
    private final ToxiproxyClient toxiproxy;
    private final GrafanaAnnotations annotations;
    private final LabConsoleProperties properties;

    public BreakpointController(
            TransactionServiceLabClient lab,
            ToxiproxySync toxiproxySync,
            ToxiproxyClient toxiproxy,
            GrafanaAnnotations annotations,
            LabConsoleProperties properties
    ) {
        this.lab = lab;
        this.toxiproxySync = toxiproxySync;
        this.toxiproxy = toxiproxy;
        this.annotations = annotations;
        this.properties = properties;
    }

    /** What the pages need to build links and embedded panels. */
    @GetMapping("/config")
    public Map<String, String> config() {
        return Map.of("grafanaUrl", properties.grafanaPublicUrl());
    }

    @GetMapping("/breakpoints")
    public JsonNode breakpoints() {
        return lab.breakpoints();
    }

    @PutMapping("/breakpoints/{id}")
    public JsonNode setBreakpoint(@PathVariable String id, @RequestBody SetValue request) {
        JsonNode state = lab.setBreakpoint(id, request.value());
        applyNetwork();
        String value = state.path("value").asString();
        annotations.annotate((state.path("active").asBoolean() ? "ON " : "OFF ") + id + " = " + value,
                "breakpoint", id);
        return state;
    }

    @GetMapping("/presets")
    public JsonNode presets() {
        return lab.presets();
    }

    @PostMapping("/presets/{name}")
    public JsonNode applyPreset(@PathVariable String name) {
        JsonNode states = lab.applyPreset(name);
        toxiproxySync.sync(states);
        annotations.annotate("Preset " + name, "preset");
        return states;
    }

    /**
     * Production behaviour everywhere: every Toxiproxy toxic first (a slow
     * database could otherwise keep the service from answering the reset),
     * then every breakpoint.
     */
    @PostMapping("/reset")
    public JsonNode reset() {
        toxiproxy.reset();
        JsonNode states = lab.reset();
        annotations.annotate("Reset: production behaviour", "reset");
        return states;
    }

    @GetMapping("/invariants")
    public JsonNode invariants(@RequestParam(defaultValue = "false") boolean refresh) {
        return lab.invariants(refresh);
    }

    /** Takes the current damage as seen, so the next exercise starts from zero. */
    @PostMapping("/invariants/baseline")
    public JsonNode recordBaseline() {
        JsonNode result = lab.post("/lab/invariants/baseline");
        annotations.annotate("Daño actual tomado como línea base", "baseline");
        return result;
    }

    private void applyNetwork() {
        try {
            toxiproxySync.sync(lab.breakpoints());
        } catch (RuntimeException e) {
            log.warn("Network breakpoints not applied yet: {}", e.getMessage());
        }
    }

    public record SetValue(String value) {
    }
}
