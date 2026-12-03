package com.finflow.labconsole.scenario;

import com.finflow.labconsole.client.FinflowApiClient;
import com.finflow.labconsole.client.GrafanaAnnotations;
import com.finflow.labconsole.client.ToxiproxyClient;
import com.finflow.labconsole.client.TransactionServiceLabClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Runs one scenario at a time on a virtual thread and streams each run's
 * progress to the pages over Server-Sent Events. One at a time on purpose:
 * two scenarios switching load and faults together would muddle both.
 */
@Component
public class ScenarioRunner {

    private static final Logger log = LoggerFactory.getLogger(ScenarioRunner.class);
    private static final int HISTORY = 20;

    private final Map<String, Scenario> scenarios;
    private final FinflowApiClient api;
    private final TransactionServiceLabClient lab;
    private final ToxiproxyClient toxiproxy;
    private final GrafanaAnnotations annotations;
    private final List<SseEmitter> emitters = new CopyOnWriteArrayList<>();
    private final Deque<ScenarioRun> history = new ArrayDeque<>();
    private volatile ScenarioRun current;

    public ScenarioRunner(
            List<Scenario> scenarios,
            FinflowApiClient api,
            TransactionServiceLabClient lab,
            ToxiproxyClient toxiproxy,
            GrafanaAnnotations annotations
    ) {
        this.scenarios = scenarios.stream()
                .sorted(Comparator.comparingInt(Scenario::labCase).thenComparing(Scenario::id))
                .collect(Collectors.toMap(Scenario::id, Function.identity(), (a, b) -> {
                    throw new IllegalStateException("Duplicate scenario id " + a.id());
                }, java.util.LinkedHashMap::new));
        this.api = api;
        this.lab = lab;
        this.toxiproxy = toxiproxy;
        this.annotations = annotations;
    }

    public List<Scenario> scenarios() {
        return List.copyOf(scenarios.values());
    }

    public Optional<Scenario> find(String id) {
        return Optional.ofNullable(scenarios.get(id));
    }

    /** Starts the scenario, or returns empty when another one is running. */
    public synchronized Optional<ScenarioRun> start(Scenario scenario) {
        if (current != null && current.getStatus() == ScenarioRun.Status.RUNNING) {
            return Optional.empty();
        }
        ScenarioRun run = new ScenarioRun(scenario.id(), scenario.title());
        current = run;
        synchronized (history) {
            history.addFirst(run);
            while (history.size() > HISTORY) {
                history.removeLast();
            }
        }
        annotations.annotate("Scenario: " + scenario.title(), "scenario", scenario.id());
        Thread.ofVirtual().name("scenario-" + scenario.id()).start(() -> execute(scenario, run));
        return Optional.of(run);
    }

    private void execute(Scenario scenario, ScenarioRun run) {
        ScenarioContext context = new ScenarioContext(api, lab, toxiproxy, run, this::publish);
        try {
            scenario.run(context);
            run.finish(run.outcome());
        } catch (Exception e) {
            log.warn("Scenario {} failed to run", scenario.id(), e);
            run.log("ERROR " + e.getMessage());
            run.finish(ScenarioRun.Status.ERROR);
        }
        publish(run);
    }

    public List<ScenarioRun> history() {
        synchronized (history) {
            return List.copyOf(history);
        }
    }

    public SseEmitter subscribe() {
        SseEmitter emitter = new SseEmitter(0L);
        emitters.add(emitter);
        emitter.onCompletion(() -> emitters.remove(emitter));
        emitter.onTimeout(() -> emitters.remove(emitter));
        emitter.onError(e -> emitters.remove(emitter));
        ScenarioRun latest = current;
        if (latest != null) {
            send(emitter, latest);
        }
        return emitter;
    }

    private void publish(ScenarioRun run) {
        emitters.forEach(emitter -> send(emitter, run));
    }

    private void send(SseEmitter emitter, ScenarioRun run) {
        try {
            emitter.send(SseEmitter.event().name("run").data(run));
        } catch (IOException | IllegalStateException e) {
            emitters.remove(emitter);
        }
    }
}
