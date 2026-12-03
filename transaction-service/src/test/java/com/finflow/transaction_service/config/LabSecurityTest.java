package com.finflow.transaction_service.config;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Checks the real {@link SecurityConfig} rule for the lab control API: only
 * LAB_ADMIN may switch breakpoints, not even ADMIN. A stub handler stands in
 * for the lab controller, which exists only in the lab profile.
 */
@WebMvcTest(LabSecurityTest.StubLabController.class)
@Import({SecurityConfig.class, LabSecurityTest.StubLabController.class})
class LabSecurityTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @Test
    void shouldRequireAuthentication() throws Exception {
        mockMvc.perform(get("/lab/breakpoints"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void shouldRejectAnAdminWithoutTheLabRole() throws Exception {
        mockMvc.perform(get("/lab/breakpoints")
                        .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_ADMIN"))))
                .andExpect(status().isForbidden());
    }

    @Test
    void shouldAllowTheLabAdmin() throws Exception {
        mockMvc.perform(get("/lab/breakpoints")
                        .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_LAB_ADMIN"))))
                .andExpect(status().isOk());
    }

    @RestController
    static class StubLabController {

        @GetMapping("/lab/breakpoints")
        String breakpoints() {
            return "[]";
        }
    }
}
