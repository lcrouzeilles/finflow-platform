package com.finflow.transaction_service.lab;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The current value of every lab breakpoint.
 *
 * <p>Values live in {@code lab.breakpoints}, one row per breakpoint switched
 * away from its fixed value, so every replica sees the same state and a
 * replica that crashed on purpose (for example {@code crash.after-commit})
 * comes back with the breakpoints it had. Each replica keeps an in-memory
 * copy refreshed every second; code on the hot path only reads that copy.
 *
 * <p>Each breakpoint is exported as {@code finflow_lab_breakpoint_active}
 * (1 when switched on), so any dashboard can show what was broken when.
 */
@LabOnly
@Component
public class LabBreakpoints {

    static final String METRIC_ACTIVE = "finflow.lab.breakpoint.active";

    private static final Logger log = LoggerFactory.getLogger(LabBreakpoints.class);

    private final Map<String, LabBreakpoint> catalog;
    private final JdbcTemplate jdbc;
    private volatile Map<String, String> values = Map.of();

    public LabBreakpoints(
            ObjectProvider<LabBreakpoint> breakpoints,
            JdbcTemplate jdbc,
            MeterRegistry meterRegistry,
            LabSchema schema
    ) {
        this.jdbc = jdbc;
        this.catalog = index(breakpoints.orderedStream().toList());
        refresh();

        catalog.values().forEach(breakpoint ->
                Gauge.builder(METRIC_ACTIVE, this, self -> self.isActive(breakpoint.id()) ? 1 : 0)
                        .description("1 while the lab breakpoint is switched away from production behaviour")
                        .tag("breakpoint", breakpoint.id())
                        .tag("case", Integer.toString(breakpoint.labCase()))
                        .register(meterRegistry));
    }

    private static Map<String, LabBreakpoint> index(List<LabBreakpoint> breakpoints) {
        Map<String, LabBreakpoint> byId = new LinkedHashMap<>();
        breakpoints.stream()
                .sorted(Comparator.comparingInt(LabBreakpoint::labCase).thenComparing(LabBreakpoint::id))
                .forEach(breakpoint -> {
                    if (byId.putIfAbsent(breakpoint.id(), breakpoint) != null) {
                        throw new IllegalStateException("Duplicate lab breakpoint id: " + breakpoint.id());
                    }
                });
        return Collections.unmodifiableMap(byId);
    }

    /** Reloads the values written by any replica. */
    @Scheduled(fixedDelayString = "${finflow.lab.refresh-interval-ms:1000}")
    public void refresh() {
        Map<String, String> loaded = new HashMap<>();
        jdbc.query("SELECT id, value FROM lab.breakpoints", row -> {
            String id = row.getString("id");
            if (catalog.containsKey(id)) {
                loaded.put(id, row.getString("value"));
            }
        });
        values = Map.copyOf(loaded);
    }

    // ---------------------------------------------------------------
    // Reads (hot path)
    // ---------------------------------------------------------------

    /** True when a TOGGLE breakpoint is switched on. */
    public boolean isOn(String id) {
        return LabBreakpoint.ON.equals(value(id));
    }

    /** Current value, or the fixed value when the breakpoint was never switched. */
    public String value(String id) {
        LabBreakpoint breakpoint = require(id);
        return values.getOrDefault(id, breakpoint.fixedValue());
    }

    /** Current value of a SLIDER breakpoint. */
    public int intValue(String id) {
        return Integer.parseInt(value(id));
    }

    public boolean isActive(String id) {
        return !require(id).isFixed(value(id));
    }

    public Optional<LabBreakpoint> find(String id) {
        return Optional.ofNullable(catalog.get(id));
    }

    public List<State> states() {
        return catalog.values().stream()
                .map(breakpoint -> state(breakpoint.id()))
                .toList();
    }

    public State state(String id) {
        LabBreakpoint breakpoint = require(id);
        String value = value(id);
        return new State(breakpoint, value, !breakpoint.isFixed(value));
    }

    // ---------------------------------------------------------------
    // Writes (dashboard, console)
    // ---------------------------------------------------------------

    /** Switches one breakpoint; the fixed value removes its row. */
    @Transactional
    public State set(String id, String value) {
        LabBreakpoint breakpoint = require(id);
        String normalized = breakpoint.normalize(value);
        write(breakpoint, normalized);
        refresh();
        log.warn("Lab breakpoint {} (case {}) set to {}", id, breakpoint.labCase(), normalized);
        return state(id);
    }

    /**
     * Replaces the whole lab state: every breakpoint not listed goes back to
     * its fixed value. All values are validated before anything is written.
     */
    @Transactional
    public List<State> replaceAll(Map<String, String> requested) {
        Map<LabBreakpoint, String> validated = new LinkedHashMap<>();
        requested.forEach((id, value) -> {
            LabBreakpoint breakpoint = require(id);
            validated.put(breakpoint, breakpoint.normalize(value));
        });

        jdbc.update("DELETE FROM lab.breakpoints");
        validated.forEach(this::write);
        refresh();
        log.warn("Lab breakpoints replaced: {}", requested);
        return states();
    }

    /** Every breakpoint back to production behaviour. */
    @Transactional
    public List<State> reset() {
        return replaceAll(Map.of());
    }

    private void write(LabBreakpoint breakpoint, String value) {
        if (breakpoint.isFixed(value)) {
            jdbc.update("DELETE FROM lab.breakpoints WHERE id = ?", breakpoint.id());
            return;
        }
        jdbc.update("""
                INSERT INTO lab.breakpoints (id, value, updated_at)
                VALUES (?, ?, now())
                ON CONFLICT (id) DO UPDATE SET value = EXCLUDED.value, updated_at = now()
                """, breakpoint.id(), value);
    }

    private LabBreakpoint require(String id) {
        LabBreakpoint breakpoint = catalog.get(id);
        if (breakpoint == null) {
            throw new IllegalStateException("Unknown lab breakpoint: " + id);
        }
        return breakpoint;
    }

    public record State(LabBreakpoint breakpoint, String value, boolean active) {
    }
}
