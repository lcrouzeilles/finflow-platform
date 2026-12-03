package com.finflow.labconsole;

import com.finflow.labconsole.client.TransactionServiceLabClient;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.json.JsonMapper;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The console starts without the lab stack (its scheduled sync only logs)
 * and serves its pages and API.
 */
@SpringBootTest(properties = "management.prometheus.metrics.export.enabled=true")
@AutoConfigureMockMvc
class LabConsoleApplicationTests {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private TransactionServiceLabClient lab;

    @Test
    void shouldServeThePages() throws Exception {
        mockMvc.perform(get("/control.html")).andExpect(status().isOk())
                .andExpect(content().string(containsString("Interruptores")));
        mockMvc.perform(get("/case.html")).andExpect(status().isOk());
        mockMvc.perform(get("/guide.js")).andExpect(status().isOk())
                .andExpect(content().string(containsString("export const GUIDE")));
    }

    @Test
    void shouldForwardBreakpointsFromTheService() throws Exception {
        when(lab.breakpoints()).thenReturn(JsonMapper.builder().build()
                .readTree("[{\"id\":\"db.latency-ms\",\"value\":\"0\"}]"));

        mockMvc.perform(get("/api/breakpoints"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value("db.latency-ms"));
    }

    @Test
    void shouldListTheScenarios() throws Exception {
        mockMvc.perform(get("/api/scenarios"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id == 'basic-transfer')]").exists());
    }

    @Test
    void shouldAnswer404ForAnUnknownScenario() throws Exception {
        mockMvc.perform(post("/api/scenarios/nope/run").contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isNotFound());
    }

    @Test
    void shouldReportTrafficStoppedAtStart() throws Exception {
        mockMvc.perform(get("/api/traffic"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("STOPPED"));
    }

    @Test
    void shouldExposePrometheusMetrics() throws Exception {
        mockMvc.perform(get("/actuator/prometheus")).andExpect(status().isOk());
    }
}
