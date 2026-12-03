package com.finflow.labconsole.scenario;

import java.util.List;

/**
 * A guided reproduction of one case of the guide. A scenario does not
 * switch breakpoints itself: it runs against whatever is active, so the
 * same run shows the damage with the case's preset loaded and no damage
 * after a reset. Its checks state what correct behaviour looks like; a
 * failed check is the damage being demonstrated, not a bug in the run.
 */
public interface Scenario {

    /** Stable id, used in URLs. */
    String id();

    /** The guide case (1-10), or 0 for general scenarios. */
    int labCase();

    String title();

    /** What it does and what to watch, shown before running. */
    String description();

    /** The preset that makes this scenario show the damage, if any. */
    default String brokenPreset() {
        return null;
    }

    void run(ScenarioContext context) throws Exception;

    /** Breakpoint ids this scenario is about, for the case page. */
    default List<String> breakpoints() {
        return List.of();
    }
}
