package com.finflow.transaction_service.lab;

import com.finflow.transaction_service.AbstractIntegrationTest;
import com.finflow.transaction_service.config.TestSecurityConfig;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The lab framework with the lab profile on: breakpoints start fixed, can be
 * switched one by one or through presets, are shared through the database,
 * and are exported as metrics together with the damage invariants.
 */
@SpringBootTest(properties = {
        "management.prometheus.metrics.export.enabled=true",
        // Scheduled refresh off: the tests call refresh() themselves.
        "finflow.lab.refresh-interval-ms=3600000",
        "finflow.lab.invariant-interval-ms=3600000"
})
@AutoConfigureMockMvc
@ActiveProfiles({"test", "lab"})
@Import({TestSecurityConfig.class, LabProfileIntegrationTest.SampleCase.class})
class LabProfileIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private LabBreakpoints breakpoints;

    @Autowired
    private JdbcTemplate jdbc;

    @AfterEach
    void resetLab() {
        breakpoints.reset();
        jdbc.update("DELETE FROM lab.invariant_baselines");
    }

    @Test
    void shouldStartWithEveryBreakpointFixed() throws Exception {
        mockMvc.perform(get("/lab/breakpoints/test.toggle"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.value").value("off"))
                .andExpect(jsonPath("$.active").value(false))
                .andExpect(jsonPath("$.labCase").value(1));

        assertThat(breakpoints.isOn("test.toggle")).isFalse();
        assertThat(breakpoints.intValue("test.slider")).isZero();
    }

    @Test
    void shouldSwitchOneBreakpoint() throws Exception {
        mockMvc.perform(put("/lab/breakpoints/test.toggle")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"value\":\"on\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(true));

        assertThat(breakpoints.isOn("test.toggle")).isTrue();
        assertThat(breakpoints.isActive("test.select")).isFalse();
    }

    @Test
    void shouldRemoveTheRowWhenSwitchedBackToFixed() {
        breakpoints.set("test.slider", "300");
        breakpoints.set("test.slider", "0");

        assertThat(jdbc.queryForObject("SELECT count(*) FROM lab.breakpoints", Integer.class)).isZero();
    }

    @Test
    void shouldRejectAValueOutsideTheBreakpointRange() throws Exception {
        mockMvc.perform(put("/lab/breakpoints/test.slider")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"value\":\"99999\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void shouldAnswer404ForAnUnknownBreakpointOrPreset() throws Exception {
        mockMvc.perform(put("/lab/breakpoints/nope")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"value\":\"on\"}"))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/lab/presets/nope"))
                .andExpect(status().isNotFound());
    }

    @Test
    void shouldApplyAPresetReplacingTheWholeState() throws Exception {
        breakpoints.set("test.slider", "500");

        mockMvc.perform(post("/lab/presets/test-broken"))
                .andExpect(status().isOk());

        assertThat(breakpoints.isOn("test.toggle")).isTrue();
        assertThat(breakpoints.value("test.select")).isEqualTo("none");
        assertThat(breakpoints.intValue("test.slider")).isZero();
    }

    @Test
    void shouldResetEveryBreakpoint() throws Exception {
        breakpoints.set("test.toggle", "on");
        breakpoints.set("test.select", "none");

        mockMvc.perform(post("/lab/reset")).andExpect(status().isOk());

        assertThat(breakpoints.states()).noneMatch(LabBreakpoints.State::active);
    }

    @Test
    void shouldSeeValuesWrittenByAnotherReplica() {
        jdbc.update("INSERT INTO lab.breakpoints (id, value) VALUES ('test.toggle', 'on')");

        breakpoints.refresh();

        assertThat(breakpoints.isOn("test.toggle")).isTrue();
    }

    @Test
    void shouldMeasureInvariantsOnDemand() throws Exception {
        mockMvc.perform(get("/lab/invariants").param("refresh", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].name").value("active_test_breakpoints"))
                .andExpect(jsonPath("$[0].value").value(0.0));

        breakpoints.set("test.toggle", "on");

        mockMvc.perform(get("/lab/invariants").param("refresh", "true"))
                .andExpect(jsonPath("$[0].value").value(1.0));
    }

    @Test
    void shouldMeasureFromTheRecordedBaseline() throws Exception {
        breakpoints.set("test.toggle", "on");
        mockMvc.perform(post("/lab/invariants/baseline"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].value").value(0.0))
                .andExpect(jsonPath("$[0].raw").value(1.0))
                .andExpect(jsonPath("$[0].baseline").value(1.0));

        mockMvc.perform(delete("/lab/invariants/baseline"))
                .andExpect(jsonPath("$[0].value").value(1.0));
    }

    @Test
    void shouldExportBreakpointsAndInvariantsAsMetrics() throws Exception {
        breakpoints.set("test.toggle", "on");

        mockMvc.perform(get("/actuator/prometheus"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(
                        "finflow_lab_breakpoint_active{breakpoint=\"test.toggle\",case=\"1\"} 1.0")))
                .andExpect(content().string(containsString(
                        "finflow_lab_breakpoint_active{breakpoint=\"test.slider\",case=\"7\"} 0.0")))
                .andExpect(content().string(containsString(
                        "finflow_lab_invariant{case=\"1\",invariant=\"active_test_breakpoints\"}")));
    }

    /** A stand-in case contributing one breakpoint of each kind. */
    @TestConfiguration
    static class SampleCase {

        @Bean
        LabBreakpoint testToggle() {
            return LabBreakpoint.toggle("test.toggle", 1, "Sample toggle");
        }

        @Bean
        LabBreakpoint testSelect() {
            return LabBreakpoint.select("test.select", 5, "Sample select", "safe", "none", "safe");
        }

        @Bean
        LabBreakpoint testSlider() {
            return LabBreakpoint.slider("test.slider", 7, "Sample slider", 0, 1000);
        }

        @Bean
        LabPreset testBroken() {
            return new LabPreset("test-broken", "Sample preset",
                    Map.of("test.toggle", "on", "test.select", "none"));
        }

        @Bean
        LabInvariant activeTestBreakpoints() {
            return LabInvariant.sql("active_test_breakpoints", 1, "Rows in lab.breakpoints",
                    "SELECT count(*) FROM lab.breakpoints WHERE id = 'test.toggle'");
        }
    }
}
