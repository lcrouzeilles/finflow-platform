package com.finflow.transaction_service.lab;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a bean that exists only in the failure lab: the {@code lab} profile
 * must be active and {@code finflow.lab.enabled} must be {@code true}. Every
 * class that can switch production behaviour to a broken variant carries it,
 * so outside the lab none of them is ever instantiated (see
 * {@link LabSafetyGuard} for the combinations that refuse to start).
 */
@Target({ElementType.TYPE, ElementType.METHOD})
@Retention(RetentionPolicy.RUNTIME)
@Documented
@Profile(LabSafetyGuard.LAB_PROFILE)
@ConditionalOnProperty(name = LabSafetyGuard.ENABLED_PROPERTY, havingValue = "true")
public @interface LabOnly {
}
