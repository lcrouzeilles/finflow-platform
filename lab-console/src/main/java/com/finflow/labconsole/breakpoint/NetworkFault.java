package com.finflow.labconsole.breakpoint;

import java.util.Map;
import java.util.function.Function;

/**
 * A breakpoint whose effect is on the network, not in the service's code:
 * its value becomes a Toxiproxy toxic on one proxy. The service only stores
 * the value; {@link ToxiproxySync} makes Toxiproxy match it.
 *
 * @param breakpoint the breakpoint id in the service catalog
 * @param proxy      the Toxiproxy proxy (lab/toxiproxy.json)
 * @param toxic      the toxic's name on that proxy
 * @param type       Toxiproxy toxic type (latency, timeout, limit_data...)
 * @param stream     downstream (responses) or upstream (requests)
 * @param attributes the toxic attributes for a breakpoint value, or null
 *                   when the value is the fixed one (no toxic)
 */
public record NetworkFault(
        String breakpoint,
        String proxy,
        String toxic,
        String type,
        String stream,
        Function<String, Map<String, Object>> attributes
) {

    /** A slider in milliseconds that delays every response through the proxy. */
    public static NetworkFault latency(String breakpoint, String proxy) {
        return new NetworkFault(breakpoint, proxy, "lab-" + breakpoint, "latency", "downstream", value -> {
            int millis = Integer.parseInt(value);
            return millis <= 0 ? null : Map.of("latency", millis, "jitter", millis / 10);
        });
    }
}
