package com.finflow.transaction_service.lab;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The presets contributed by each case, checked at startup against the
 * breakpoint catalog so a typo fails the boot instead of a dashboard click.
 */
@LabOnly
@Component
public class LabPresets {

    private final Map<String, LabPreset> byName = new LinkedHashMap<>();
    private final LabBreakpoints breakpoints;

    public LabPresets(ObjectProvider<LabPreset> presets, LabBreakpoints breakpoints) {
        this.breakpoints = breakpoints;
        presets.orderedStream()
                .sorted(Comparator.comparing(LabPreset::name))
                .forEach(preset -> {
                    preset.values().forEach((id, value) -> breakpoints.find(id)
                            .orElseThrow(() -> new IllegalStateException(
                                    "Preset " + preset.name() + " uses unknown breakpoint " + id))
                            .normalize(value));
                    if (byName.putIfAbsent(preset.name(), preset) != null) {
                        throw new IllegalStateException("Duplicate lab preset: " + preset.name());
                    }
                });
    }

    public List<LabPreset> all() {
        return List.copyOf(byName.values());
    }

    public Optional<LabPreset> find(String name) {
        return Optional.ofNullable(byName.get(name));
    }

    public List<LabBreakpoints.State> apply(LabPreset preset) {
        return breakpoints.replaceAll(preset.values());
    }
}
