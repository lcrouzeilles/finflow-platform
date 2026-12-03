package com.finflow.labconsole.traffic;

import com.finflow.labconsole.client.ApiCall;
import com.finflow.labconsole.client.FinflowApiClient;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.LongAdder;
import java.util.concurrent.locks.LockSupport;

/**
 * Steady mixed load on the API, so switching a breakpoint shows its effect
 * live without running a scenario. Requests start at a fixed rate (open
 * model, like real users who do not wait for each other) on virtual threads,
 * capped at {@value #MAX_IN_FLIGHT} in flight so a stalled dependency cannot
 * pile up unbounded work in the console itself.
 *
 * <p>Outcomes are exported as {@code lab_traffic_requests_total{action,outcome}}
 * and {@code lab_traffic_latency_seconds{action}}.
 */
@Component
public class TrafficGenerator {

    public static final int MAX_IN_FLIGHT = 200;
    public static final int MAX_RATE = 500;

    public enum State { STOPPED, PREPARING, RUNNING, FAILED }

    private static final Logger log = LoggerFactory.getLogger(TrafficGenerator.class);

    private final FinflowApiClient api;
    private final List<TrafficAction> actions;
    private final int totalWeight;
    private final MeterRegistry meterRegistry;
    private final ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor();
    private final Semaphore inFlight = new Semaphore(MAX_IN_FLIGHT);
    private final Map<String, LongAdder> outcomes = new ConcurrentHashMap<>();
    private final LongAdder skipped = new LongAdder();
    private final Map<String, String> lastErrors = new ConcurrentHashMap<>();

    private volatile State state = State.STOPPED;
    private volatile int rate = 10;
    private volatile String error;
    private volatile TrafficPool pool;
    private Thread loop;

    public TrafficGenerator(FinflowApiClient api, List<TrafficAction> actions, MeterRegistry meterRegistry) {
        this.api = api;
        this.actions = List.copyOf(actions);
        this.totalWeight = actions.stream().mapToInt(TrafficAction::weight).sum();
        this.meterRegistry = meterRegistry;
    }

    public synchronized Status start(int requestsPerSecond) {
        setRate(requestsPerSecond);
        if (state == State.RUNNING || state == State.PREPARING) {
            return status();
        }
        state = State.PREPARING;
        error = null;
        loop = Thread.ofPlatform().name("lab-traffic").daemon().start(this::runLoop);
        return status();
    }

    public synchronized Status stop() {
        state = State.STOPPED;
        if (loop != null) {
            loop.interrupt();
        }
        return status();
    }

    public void setRate(int requestsPerSecond) {
        rate = Math.max(1, Math.min(MAX_RATE, requestsPerSecond));
    }

    public Status status() {
        Map<String, Long> counts = new TreeMap<>();
        outcomes.forEach((key, adder) -> counts.put(key, adder.sum()));
        return new Status(state, rate, MAX_IN_FLIGHT - inFlight.availablePermits(),
                skipped.sum(), counts, Map.copyOf(lastErrors), error,
                actions.stream().map(a -> a.name() + " x" + a.weight()).toList());
    }

    /** The prepared accounts, or null before the first start. */
    public TrafficPool pool() {
        return pool;
    }

    private void runLoop() {
        try {
            if (pool == null) {
                pool = TrafficPool.prepare(api);
            }
            if (state != State.PREPARING) {
                return;
            }
            state = State.RUNNING;
            long next = System.nanoTime();
            while (state == State.RUNNING && !Thread.currentThread().isInterrupted()) {
                next += 1_000_000_000L / rate;
                if (inFlight.tryAcquire()) {
                    TrafficAction action = pick();
                    workers.submit(() -> execute(action));
                } else {
                    skipped.increment();
                }
                long wait = next - System.nanoTime();
                if (wait > 0) {
                    LockSupport.parkNanos(wait);
                } else if (wait < -1_000_000_000L) {
                    next = System.nanoTime(); // fell behind by over a second: do not burst to catch up
                }
            }
        } catch (RuntimeException e) {
            log.warn("Background traffic failed: {}", e.getMessage());
            error = e.getMessage();
            state = State.FAILED;
        }
    }

    private void execute(TrafficAction action) {
        try {
            ApiCall call = action.run(pool);
            String outcome = call.outcome();
            if (call.status() == 0 || call.status() >= 500) {
                lastErrors.put(action.name(), outcome + (call.error() != null ? " " + call.error() : " " + call.body()));
            }
            outcomes.computeIfAbsent(action.name() + " " + outcome, k -> new LongAdder()).increment();
            meterRegistry.counter("lab.traffic.requests", "action", action.name(), "outcome", outcome).increment();
            Timer.builder("lab.traffic.latency").tag("action", action.name())
                    .publishPercentileHistogram()
                    .register(meterRegistry)
                    .record(Duration.ofMillis(call.millis()));
        } catch (RuntimeException e) {
            lastErrors.put(action.name(), e.getMessage());
            outcomes.computeIfAbsent(action.name() + " error", k -> new LongAdder()).increment();
            meterRegistry.counter("lab.traffic.requests", "action", action.name(), "outcome", "error").increment();
        } finally {
            inFlight.release();
        }
    }

    private TrafficAction pick() {
        int roll = ThreadLocalRandom.current().nextInt(totalWeight);
        for (TrafficAction action : actions) {
            roll -= action.weight();
            if (roll < 0) {
                return action;
            }
        }
        return actions.getLast();
    }

    @PreDestroy
    void shutdown() {
        stop();
        workers.shutdownNow();
    }

    public record Status(
            State state,
            int rate,
            int inFlight,
            long skipped,
            Map<String, Long> outcomes,
            Map<String, String> lastErrors,
            String error,
            List<String> actions
    ) {
    }
}
