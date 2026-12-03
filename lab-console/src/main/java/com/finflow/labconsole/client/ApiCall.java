package com.finflow.labconsole.client;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.MissingNode;

/**
 * The outcome of one call to the FinFlow API as a client sees it: status,
 * body and elapsed time. Error statuses are outcomes too (a 409 or 422 is
 * often what a scenario is looking for), so nothing here throws.
 *
 * @param status HTTP status, or 0 when the call failed before any response
 *               (timeout, connection refused)
 * @param body   the JSON body, or a missing node
 * @param millis elapsed time
 * @param error  the transport error when {@code status} is 0
 */
public record ApiCall(int status, JsonNode body, long millis, String error) {

    public static ApiCall failed(String error, long millis) {
        return new ApiCall(0, MissingNode.getInstance(), millis, error);
    }

    public boolean is2xx() {
        return status >= 200 && status < 300;
    }

    public String text(String field) {
        return body.path(field).asString("");
    }

    /** Short label for logs and metrics: the status, or "timeout"/"error". */
    public String outcome() {
        if (status != 0) {
            return Integer.toString(status);
        }
        return error != null && error.toLowerCase().contains("timed out") ? "timeout" : "error";
    }
}
