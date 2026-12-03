package com.finflow.labconsole.scenario;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** One execution of a scenario, as the page shows it while it runs. */
public class ScenarioRun {

    public enum Status {
        RUNNING,
        /** Every check held: no damage with the current breakpoints. */
        CORRECT,
        /** At least one check failed: the damage the case describes. */
        DAMAGED,
        /** The run itself could not complete (set-up failed, stack down). */
        ERROR
    }

    public record Check(String name, boolean correct, String detail) {
    }

    private final String id = UUID.randomUUID().toString();
    private final String scenarioId;
    private final String title;
    private final Instant startedAt = Instant.now();
    private final List<String> lines = new ArrayList<>();
    private final List<Check> checks = new ArrayList<>();
    private volatile Instant finishedAt;
    private volatile Status status = Status.RUNNING;

    ScenarioRun(String scenarioId, String title) {
        this.scenarioId = scenarioId;
        this.title = title;
    }

    synchronized void log(String line) {
        lines.add(line);
    }

    synchronized void check(String name, boolean correct, String detail) {
        checks.add(new Check(name, correct, detail));
        lines.add((correct ? "OK   " : "DAÑO ") + name + (detail == null ? "" : ": " + detail));
    }

    synchronized void finish(Status finalStatus) {
        status = finalStatus;
        finishedAt = Instant.now();
    }

    synchronized Status outcome() {
        return checks.stream().allMatch(Check::correct) ? Status.CORRECT : Status.DAMAGED;
    }

    public String getId() {
        return id;
    }

    public String getScenarioId() {
        return scenarioId;
    }

    public String getTitle() {
        return title;
    }

    public Instant getStartedAt() {
        return startedAt;
    }

    public Instant getFinishedAt() {
        return finishedAt;
    }

    public Status getStatus() {
        return status;
    }

    public synchronized List<String> getLines() {
        return List.copyOf(lines);
    }

    public synchronized List<Check> getChecks() {
        return List.copyOf(checks);
    }
}
