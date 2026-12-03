package com.finflow.transaction_service.lab;

import com.finflow.transaction_service.AbstractIntegrationTest;
import com.finflow.transaction_service.config.TestSecurityConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Without the lab profile the lab does not exist: no lab bean other than
 * the always-on {@link LabSafetyGuard}, no lab schema, and no /lab routes.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestSecurityConfig.class)
class LabInertOutsideLabProfileTest extends AbstractIntegrationTest {

    @Autowired
    private ApplicationContext context;

    @Autowired
    private MockMvc mockMvc;

    @Test
    void shouldCreateNoLabBeanExceptTheSafetyGuard() {
        String labPackage = LabSafetyGuard.class.getPackageName();

        assertThat(Arrays.stream(context.getBeanDefinitionNames())
                .map(context::getType)
                .filter(type -> type != null && type.getPackageName().startsWith(labPackage)))
                .containsExactly(LabSafetyGuard.class);
    }

    @Test
    void shouldNotRouteTheLabApi() throws Exception {
        mockMvc.perform(get("/lab/breakpoints")).andExpect(status().isNotFound());
        mockMvc.perform(post("/lab/reset")).andExpect(status().isNotFound());
    }
}
