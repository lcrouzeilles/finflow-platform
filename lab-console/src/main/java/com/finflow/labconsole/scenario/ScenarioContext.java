package com.finflow.labconsole.scenario;

import com.finflow.labconsole.client.ApiCall;
import com.finflow.labconsole.client.FinflowApiClient;
import com.finflow.labconsole.client.ToxiproxyClient;
import com.finflow.labconsole.client.TransactionServiceLabClient;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * What a scenario uses: the clients, a progress log streamed to the page,
 * checks that record correct-vs-damaged outcomes, and helpers for the
 * set-up every scenario repeats.
 */
public class ScenarioContext {

    private final FinflowApiClient api;
    private final TransactionServiceLabClient lab;
    private final ToxiproxyClient toxiproxy;
    private final ScenarioRun run;
    private final Consumer<ScenarioRun> onChange;

    ScenarioContext(
            FinflowApiClient api,
            TransactionServiceLabClient lab,
            ToxiproxyClient toxiproxy,
            ScenarioRun run,
            Consumer<ScenarioRun> onChange
    ) {
        this.api = api;
        this.lab = lab;
        this.toxiproxy = toxiproxy;
        this.run = run;
        this.onChange = onChange;
    }

    public FinflowApiClient api() {
        return api;
    }

    public TransactionServiceLabClient lab() {
        return lab;
    }

    public ToxiproxyClient toxiproxy() {
        return toxiproxy;
    }

    public void log(String format, Object... args) {
        run.log(String.format(format, args));
        onChange.accept(run);
    }

    /**
     * Records whether the system behaved correctly. A failed check is the
     * damage the case is about.
     */
    public boolean check(String name, boolean correct, String detail) {
        run.check(name, correct, detail);
        onChange.accept(run);
        return correct;
    }

    /** Creates an account and funds it through deposit + webhook. */
    public UUID fundedAccount(BigDecimal amount) {
        ApiCall created = api.createAccount();
        require(created, "create account");
        UUID id = UUID.fromString(created.text("id"));
        if (amount.signum() > 0) {
            require(api.fund(id, amount), "fund account");
        }
        return id;
    }

    /** The service's value for one invariant, measured now. */
    public double invariant(String name) {
        for (JsonNode invariant : lab.invariants(true)) {
            if (name.equals(invariant.path("name").asString())) {
                return invariant.path("value").asDouble(Double.NaN);
            }
        }
        throw new IllegalStateException("Unknown invariant " + name);
    }

    /** Fails the run (an error, not damage) when set-up does not work. */
    public static ApiCall require(ApiCall call, String what) {
        if (!call.is2xx()) {
            throw new IllegalStateException(what + " failed: " + call.outcome() + " " + call.body()
                    + (call.error() == null ? "" : " " + call.error()));
        }
        return call;
    }
}
