package com.finflow.transaction_service.lab;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Lab control API, used by the Grafana {@code lab-control} dashboard and
 * the lab console (both through lab-console). Requires the LAB_ADMIN role
 * and does not exist outside the lab profile, so these routes answer 404
 * in every other environment.
 */
@LabOnly
@RestController
@RequestMapping("/lab")
public class LabController {

    private final LabBreakpoints breakpoints;
    private final LabPresets presets;
    private final LabInvariantChecker invariants;

    public LabController(LabBreakpoints breakpoints, LabPresets presets, LabInvariantChecker invariants) {
        this.breakpoints = breakpoints;
        this.presets = presets;
        this.invariants = invariants;
    }

    @GetMapping("/breakpoints")
    public List<BreakpointResponse> breakpoints() {
        return breakpoints.states().stream().map(BreakpointResponse::from).toList();
    }

    @GetMapping("/breakpoints/{id}")
    public BreakpointResponse breakpoint(@PathVariable String id) {
        return BreakpointResponse.from(breakpoints.state(existing(id).id()));
    }

    @PutMapping("/breakpoints/{id}")
    public BreakpointResponse setBreakpoint(
            @PathVariable String id,
            @Valid @RequestBody SetBreakpointRequest request
    ) {
        return BreakpointResponse.from(breakpoints.set(existing(id).id(), request.value()));
    }

    @GetMapping("/presets")
    public List<PresetResponse> presets() {
        return presets.all().stream()
                .map(preset -> new PresetResponse(preset.name(), preset.description(), preset.values()))
                .toList();
    }

    @PostMapping("/presets/{name}")
    public List<BreakpointResponse> applyPreset(@PathVariable String name) {
        LabPreset preset = presets.find(name)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Unknown lab preset: " + name));
        return presets.apply(preset).stream().map(BreakpointResponse::from).toList();
    }

    /** Every breakpoint back to production behaviour. */
    @PostMapping("/reset")
    public List<BreakpointResponse> reset() {
        return breakpoints.reset().stream().map(BreakpointResponse::from).toList();
    }

    /**
     * Last measured invariants; {@code refresh=true} measures them now
     * (used by scenarios right after a run).
     */
    @GetMapping("/invariants")
    public List<InvariantResponse> invariants(@RequestParam(defaultValue = "false") boolean refresh) {
        List<LabInvariantChecker.Result> results = refresh ? invariants.check() : invariants.results();
        return results.stream().map(InvariantResponse::from).toList();
    }

    /** Takes the current damage as seen: invariants measure from zero again. */
    @PostMapping("/invariants/baseline")
    public List<InvariantResponse> recordBaseline() {
        return invariants.recordBaseline().stream().map(InvariantResponse::from).toList();
    }

    @DeleteMapping("/invariants/baseline")
    public List<InvariantResponse> clearBaseline() {
        return invariants.clearBaseline().stream().map(InvariantResponse::from).toList();
    }

    private LabBreakpoint existing(String id) {
        return breakpoints.find(id)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Unknown lab breakpoint: " + id));
    }

    public record SetBreakpointRequest(@NotBlank String value) {
    }

    public record BreakpointResponse(
            String id,
            int labCase,
            String description,
            LabBreakpoint.Kind kind,
            String value,
            String fixedValue,
            boolean active,
            List<String> options,
            Integer min,
            Integer max
    ) {
        static BreakpointResponse from(LabBreakpoints.State state) {
            LabBreakpoint breakpoint = state.breakpoint();
            boolean slider = breakpoint.kind() == LabBreakpoint.Kind.SLIDER;
            return new BreakpointResponse(
                    breakpoint.id(),
                    breakpoint.labCase(),
                    breakpoint.description(),
                    breakpoint.kind(),
                    state.value(),
                    breakpoint.fixedValue(),
                    state.active(),
                    breakpoint.options(),
                    slider ? breakpoint.min() : null,
                    slider ? breakpoint.max() : null
            );
        }
    }

    public record PresetResponse(String name, String description, Map<String, String> values) {
    }

    public record InvariantResponse(
            String name,
            int labCase,
            String description,
            Double value,
            Double raw,
            double baseline,
            Instant checkedAt
    ) {
        static InvariantResponse from(LabInvariantChecker.Result result) {
            LabInvariant invariant = result.invariant();
            Double value = Double.isNaN(result.value()) ? null : result.value();
            Double raw = Double.isNaN(result.raw()) ? null : result.raw();
            return new InvariantResponse(invariant.name(), invariant.labCase(), invariant.description(),
                    value, raw, result.baseline(), result.checkedAt());
        }
    }
}
