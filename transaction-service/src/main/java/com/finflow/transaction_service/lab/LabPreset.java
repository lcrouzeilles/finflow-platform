package com.finflow.transaction_service.lab;

import java.util.Map;

/**
 * A named set of breakpoint values loaded in one step, typically the
 * combination that reproduces one case of the guide ("case-5-broken").
 * Applying a preset replaces the whole lab state.
 */
public record LabPreset(String name, String description, Map<String, String> values) {

    public LabPreset {
        values = Map.copyOf(values);
    }
}
