package com.finflow.transaction_service.lab.case01;

import com.finflow.transaction_service.lab.LabBreakpoint;
import com.finflow.transaction_service.lab.LabBreakpoints;
import com.finflow.transaction_service.lab.LabOnly;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * {@code crash.next-commit}: the process dies right after a commit, before
 * anything else happens. One-shot: the breakpoint is switched off before
 * dying, so the restarted process does not crash again.
 *
 * <p>{@code finflow.lab.crash-mode=halt} (the default) calls
 * {@link Runtime#halt}, like a kill -9: no shutdown hooks, no flushing.
 * Tests use {@code throw}.
 */
@LabOnly
@Component
public class LabCrash {

    private static final Logger log = LoggerFactory.getLogger(LabCrash.class);

    private final LabBreakpoints breakpoints;
    private final boolean halt;

    public LabCrash(LabBreakpoints breakpoints, @Value("${finflow.lab.crash-mode:halt}") String mode) {
        this.breakpoints = breakpoints;
        this.halt = !"throw".equals(mode);
    }

    public void maybeCrash(String where) {
        if (!LabBreakpoint.ON.equals(breakpoints.value(Case01Lab.CRASH_NEXT_COMMIT))) {
            return;
        }
        breakpoints.set(Case01Lab.CRASH_NEXT_COMMIT, LabBreakpoint.OFF);
        log.error("LAB: simulated crash {} (crash.next-commit)", where);
        if (halt) {
            Runtime.getRuntime().halt(137);
        }
        throw new SimulatedCrashException(where);
    }

    public static class SimulatedCrashException extends RuntimeException {
        SimulatedCrashException(String where) {
            super("Simulated crash " + where);
        }
    }
}
