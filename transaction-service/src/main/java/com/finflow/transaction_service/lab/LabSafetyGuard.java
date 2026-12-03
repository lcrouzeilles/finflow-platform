package com.finflow.transaction_service.lab;

import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.Set;

/**
 * Refuses to start the service when the failure lab could be switched on
 * where it must not be. This bean has no profile on purpose: it runs in
 * every environment.
 *
 * <ul>
 *   <li>{@code finflow.lab.enabled=true} without the {@code lab} profile
 *       (someone copied the property into a real environment).</li>
 *   <li>The {@code lab} profile together with a production profile.</li>
 * </ul>
 */
@Component
public class LabSafetyGuard {

    public static final String LAB_PROFILE = "lab";
    public static final String ENABLED_PROPERTY = "finflow.lab.enabled";

    static final Set<String> PRODUCTION_PROFILES = Set.of("prod", "production");

    public LabSafetyGuard(Environment environment) {
        check(environment);
    }

    static void check(Environment environment) {
        Set<String> profiles = Set.copyOf(Arrays.asList(environment.getActiveProfiles()));
        boolean labProfile = profiles.contains(LAB_PROFILE);
        boolean enabled = environment.getProperty(ENABLED_PROPERTY, Boolean.class, false);

        if (enabled && !labProfile) {
            throw new IllegalStateException(
                    ENABLED_PROPERTY + "=true requires the '" + LAB_PROFILE
                            + "' profile; refusing to start with lab breakpoints outside the lab");
        }
        if (labProfile && profiles.stream().anyMatch(PRODUCTION_PROFILES::contains)) {
            throw new IllegalStateException(
                    "The '" + LAB_PROFILE + "' profile cannot run together with a production profile "
                            + PRODUCTION_PROFILES + "; active profiles: " + profiles);
        }
    }
}
