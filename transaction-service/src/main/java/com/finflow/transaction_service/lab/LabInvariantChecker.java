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

import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Evaluates every {@link LabInvariant} on a schedule and exports the result
 * as {@code finflow_lab_invariant{invariant,case}}. Each replica measures the
 * same database, so dashboards aggregate with {@code max by (invariant)}.
 *
 * <p>The queries run on a timer, not on each scrape, so a slow query on a
 * large table cannot stall the Prometheus endpoint. A failing query is
 * exported as NaN and logged; it never stops the other invariants.
 *
 * <p>Values are reported relative to a baseline ({@code lab.invariant_baselines},
 * 0 until one is recorded): damage stays in the data after its breakpoint is
 * switched off, so recording the current values as seen lets the next
 * exercise start from zero.
 */
@LabOnly
@Component
public class LabInvariantChecker {

    static final String METRIC = "finflow.lab.invariant";

    private static final Logger log = LoggerFactory.getLogger(LabInvariantChecker.class);

    private final List<LabInvariant> invariants;
    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final Map<String, Result> results = new ConcurrentHashMap<>();

    public LabInvariantChecker(
            ObjectProvider<LabInvariant> invariants,
            JdbcTemplate jdbc,
            MeterRegistry meterRegistry,
            LabSchema schema
    ) {
        this.invariants = invariants.orderedStream()
                .sorted(Comparator.comparingInt(LabInvariant::labCase).thenComparing(LabInvariant::name))
                .toList();
        this.jdbc = jdbc;
        this.clock = Clock.systemUTC();

        this.invariants.forEach(invariant ->
                Gauge.builder(METRIC, this, self -> self.lastValue(invariant.name()))
                        .description("Lab damage measure; 0 while the system behaves correctly")
                        .tag("invariant", invariant.name())
                        .tag("case", Integer.toString(invariant.labCase()))
                        .register(meterRegistry));
    }

    @Scheduled(
            initialDelayString = "${finflow.lab.invariant-interval-ms:5000}",
            fixedDelayString = "${finflow.lab.invariant-interval-ms:5000}"
    )
    public void scheduledCheck() {
        check();
    }

    /** Measures every invariant now and returns the results. */
    public List<Result> check() {
        Instant now = clock.instant();
        Map<String, Double> baselines = baselines();
        for (LabInvariant invariant : invariants) {
            double raw;
            try {
                raw = invariant.measure().applyAsDouble(jdbc);
            } catch (RuntimeException e) {
                log.warn("Lab invariant {} could not be measured: {}", invariant.name(), e.getMessage());
                raw = Double.NaN;
            }
            double baseline = baselines.getOrDefault(invariant.name(), 0.0);
            results.put(invariant.name(), new Result(invariant, raw - baseline, raw, baseline, now));
        }
        return results();
    }

    /** Takes the current raw values as the new zero of every invariant. */
    @Transactional
    public List<Result> recordBaseline() {
        for (LabInvariant invariant : invariants) {
            double raw = invariant.measure().applyAsDouble(jdbc);
            jdbc.update("""
                    INSERT INTO lab.invariant_baselines (name, value, recorded_at) VALUES (?, ?, now())
                    ON CONFLICT (name) DO UPDATE SET value = EXCLUDED.value, recorded_at = now()
                    """, invariant.name(), raw);
        }
        log.warn("Lab invariant baselines recorded");
        return check();
    }

    /** Measures from scratch again: every baseline back to 0. */
    public List<Result> clearBaseline() {
        jdbc.update("DELETE FROM lab.invariant_baselines");
        return check();
    }

    private Map<String, Double> baselines() {
        Map<String, Double> baselines = new HashMap<>();
        jdbc.query("SELECT name, value FROM lab.invariant_baselines",
                row -> { baselines.put(row.getString("name"), row.getDouble("value")); });
        return baselines;
    }

    /** The last measured values, without querying again. */
    public List<Result> results() {
        return invariants.stream()
                .map(invariant -> results.getOrDefault(
                        invariant.name(), new Result(invariant, Double.NaN, Double.NaN, 0, null)))
                .toList();
    }

    private double lastValue(String name) {
        Result result = results.get(name);
        return result == null ? Double.NaN : result.value();
    }

    /**
     * @param value    damage since the baseline (what dashboards show)
     * @param raw      the measured value
     * @param baseline the value recorded as already seen
     */
    public record Result(LabInvariant invariant, double value, double raw, double baseline, Instant checkedAt) {
    }
}
