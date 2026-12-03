package com.finflow.labconsole.traffic;

import com.finflow.labconsole.client.ApiCall;

/**
 * One kind of request in the background traffic. Cases add actions for
 * the flows they introduce (withdrawals, external transfers, listings), so
 * the traffic exercises everything a breakpoint can affect.
 */
public interface TrafficAction {

    /** Metric tag and label in the console. */
    String name();

    /** Relative frequency among all actions. */
    int weight();

    ApiCall run(TrafficPool pool);
}
