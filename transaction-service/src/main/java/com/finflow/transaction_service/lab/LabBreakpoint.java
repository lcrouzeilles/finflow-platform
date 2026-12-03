package com.finflow.transaction_service.lab;

import java.util.List;
import java.util.Objects;

/**
 * One point in a flow where the lab can switch production behaviour to the
 * broken variant described in the guide (for example
 * {@code consumer.no-dedup}). Breakpoints are independent and can be
 * combined, so the effect of one failure on the rest of the system is
 * visible.
 *
 * <p>The {@code fixedValue} is the production behaviour and the default:
 * a breakpoint is active whenever its current value differs from it.
 *
 * @param id          stable identifier, used by the API, metrics and dashboards
 * @param labCase     the guide case (1-10) the breakpoint belongs to
 * @param description what switching it on breaks, in the guide's words
 * @param kind        how the value is chosen in the dashboard
 * @param fixedValue  the production (fixed) value
 * @param options     allowed values for TOGGLE and SELECT, empty for SLIDER
 * @param min         lowest value for SLIDER
 * @param max         highest value for SLIDER
 */
public record LabBreakpoint(
        String id,
        int labCase,
        String description,
        Kind kind,
        String fixedValue,
        List<String> options,
        int min,
        int max
) {

    public static final String OFF = "off";
    public static final String ON = "on";

    public enum Kind { TOGGLE, SELECT, SLIDER }

    public LabBreakpoint {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(fixedValue, "fixedValue");
        options = List.copyOf(options);
        if (labCase < 1 || labCase > 10) {
            throw new IllegalArgumentException("Breakpoint " + id + ": case must be 1-10");
        }
    }

    /** An on/off breakpoint; off is the production behaviour. */
    public static LabBreakpoint toggle(String id, int labCase, String description) {
        return new LabBreakpoint(id, labCase, description, Kind.TOGGLE, OFF, List.of(OFF, ON), 0, 0);
    }

    /** A choice between variants; {@code fixedValue} is the production one. */
    public static LabBreakpoint select(
            String id, int labCase, String description, String fixedValue, String... options) {
        List<String> allowed = List.of(options);
        if (!allowed.contains(fixedValue)) {
            throw new IllegalArgumentException("Breakpoint " + id + ": fixed value must be one of " + allowed);
        }
        return new LabBreakpoint(id, labCase, description, Kind.SELECT, fixedValue, allowed, 0, 0);
    }

    /** A number (latency in ms, a delay); 0 is the production behaviour. */
    public static LabBreakpoint slider(String id, int labCase, String description, int min, int max) {
        if (min > 0 || max <= 0) {
            throw new IllegalArgumentException("Breakpoint " + id + ": slider range must include 0");
        }
        return new LabBreakpoint(id, labCase, description, Kind.SLIDER, "0", List.of(), min, max);
    }

    /**
     * Returns the canonical form of {@code value} or throws
     * {@link IllegalArgumentException} when it is not allowed.
     */
    public String normalize(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Breakpoint " + id + ": value is required");
        }
        String trimmed = value.trim();
        if (kind == Kind.SLIDER) {
            int number;
            try {
                number = Integer.parseInt(trimmed);
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("Breakpoint " + id + ": value must be a number");
            }
            if (number < min || number > max) {
                throw new IllegalArgumentException(
                        "Breakpoint " + id + ": value must be between " + min + " and " + max);
            }
            return Integer.toString(number);
        }
        String lower = trimmed.toLowerCase();
        if (!options.contains(lower)) {
            throw new IllegalArgumentException("Breakpoint " + id + ": value must be one of " + options);
        }
        return lower;
    }

    public boolean isFixed(String value) {
        return fixedValue.equals(value);
    }
}
