package com.finflow.labconsole.scenario;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;

@RestController
@RequestMapping("/api/scenarios")
public class ScenarioController {

    private final ScenarioRunner runner;

    public ScenarioController(ScenarioRunner runner) {
        this.runner = runner;
    }

    @GetMapping
    public List<ScenarioInfo> scenarios() {
        return runner.scenarios().stream()
                .map(s -> new ScenarioInfo(s.id(), s.labCase(), s.title(), s.description(),
                        s.brokenPreset(), s.breakpoints()))
                .toList();
    }

    @PostMapping("/{id}/run")
    public ScenarioRun run(@PathVariable String id) {
        Scenario scenario = runner.find(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown scenario " + id));
        return runner.start(scenario)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT,
                        "Another scenario is running; wait for it to finish"));
    }

    @GetMapping("/runs")
    public List<ScenarioRun> runs() {
        return runner.history();
    }

    @GetMapping("/events")
    public SseEmitter events() {
        return runner.subscribe();
    }

    public record ScenarioInfo(
            String id,
            int labCase,
            String title,
            String description,
            String brokenPreset,
            List<String> breakpoints
    ) {
    }
}
