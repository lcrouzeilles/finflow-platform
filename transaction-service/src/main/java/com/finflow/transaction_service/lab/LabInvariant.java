package com.finflow.transaction_service.lab;

import org.springframework.jdbc.core.JdbcTemplate;

import java.util.function.ToDoubleFunction;

/**
 * A measure of damage that is 0 while the system behaves correctly: lost
 * events, duplicate debits, negative balances, ledger drift. Switching a
 * breakpoint on should make its case's invariant grow; switching it off
 * stops the growth (and, for gauges of current state, brings it back to 0
 * once the data is repaired or reset).
 *
 * @param name        metric tag and API key, e.g. {@code negative_balances}
 * @param labCase     the guide case (1-10) it measures
 * @param description what a non-zero value means
 * @param measure     computes the current value
 */
public record LabInvariant(
        String name,
        int labCase,
        String description,
        ToDoubleFunction<JdbcTemplate> measure
) {

    /** An invariant computed by a single-value SQL query. */
    public static LabInvariant sql(String name, int labCase, String description, String query) {
        return new LabInvariant(name, labCase, description, jdbc -> {
            Double value = jdbc.queryForObject(query, Double.class);
            return value == null ? 0 : value;
        });
    }
}
