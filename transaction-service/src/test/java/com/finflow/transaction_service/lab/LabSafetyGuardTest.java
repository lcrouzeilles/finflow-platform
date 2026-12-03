package com.finflow.transaction_service.lab;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LabSafetyGuardTest {

    @Test
    void shouldStartWithoutTheLab() {
        assertThatCode(() -> LabSafetyGuard.check(new MockEnvironment()))
                .doesNotThrowAnyException();
    }

    @Test
    void shouldStartInTheLab() {
        MockEnvironment environment = new MockEnvironment()
                .withProperty(LabSafetyGuard.ENABLED_PROPERTY, "true");
        environment.setActiveProfiles("docker", "lab");

        assertThatCode(() -> LabSafetyGuard.check(environment)).doesNotThrowAnyException();
    }

    @Test
    void shouldRefuseTheEnabledPropertyWithoutTheLabProfile() {
        MockEnvironment environment = new MockEnvironment()
                .withProperty(LabSafetyGuard.ENABLED_PROPERTY, "true");
        environment.setActiveProfiles("docker");

        assertThatThrownBy(() -> LabSafetyGuard.check(environment))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("requires the 'lab' profile");
    }

    @Test
    void shouldRefuseTheLabProfileNextToProduction() {
        MockEnvironment environment = new MockEnvironment();
        environment.setActiveProfiles("lab", "prod");

        assertThatThrownBy(() -> LabSafetyGuard.check(environment))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("production profile");
    }

    // ---------------------------------------------------------------
    // @LabOnly needs both the profile and the property
    // ---------------------------------------------------------------

    private final ApplicationContextRunner runner =
            new ApplicationContextRunner().withUserConfiguration(LabOnlyConfig.class);

    @Test
    void labOnlyBeansNeedTheProfileAndTheProperty() {
        runner.withPropertyValues("spring.profiles.active=lab", LabSafetyGuard.ENABLED_PROPERTY + "=true")
                .run(context -> assertThat(context).hasSingleBean(LabOnlyBean.class));
    }

    @Test
    void labOnlyBeansAreAbsentWithoutTheProperty() {
        runner.withPropertyValues("spring.profiles.active=lab")
                .run(context -> assertThat(context).doesNotHaveBean(LabOnlyBean.class));
    }

    @Test
    void labOnlyBeansAreAbsentWithoutTheProfile() {
        runner.withPropertyValues(LabSafetyGuard.ENABLED_PROPERTY + "=true")
                .run(context -> assertThat(context).doesNotHaveBean(LabOnlyBean.class));
    }

    @Configuration
    static class LabOnlyConfig {

        @Bean
        @LabOnly
        LabOnlyBean labOnlyBean() {
            return new LabOnlyBean();
        }
    }

    static class LabOnlyBean {
    }
}
