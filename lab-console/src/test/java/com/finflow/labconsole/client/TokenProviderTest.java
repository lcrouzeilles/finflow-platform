package com.finflow.labconsole.client;

import com.finflow.labconsole.config.LabConsoleProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class TokenProviderTest {

    static final LabConsoleProperties PROPERTIES = properties();

    private MockRestServiceServer keycloak;
    private TokenProvider tokens;
    private MutableClock clock;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://keycloak/token");
        keycloak = MockRestServiceServer.bindTo(builder).build();
        clock = new MutableClock(Instant.parse("2026-12-03T10:00:00Z"));
        tokens = new TokenProvider(builder.build(), PROPERTIES, clock);
    }

    @Test
    void shouldRequestATokenWithTheIssuerHostAndCacheIt() {
        keycloak.expect(requestTo("http://keycloak/token"))
                .andExpect(method(org.springframework.http.HttpMethod.POST))
                .andExpect(header("Host", "localhost:8081"))
                .andExpect(content().formDataContains(java.util.Map.of(
                        "grant_type", "password", "client_id", "finflow-lab", "username", "lab-admin")))
                .andRespond(withSuccess("{\"access_token\":\"abc\",\"expires_in\":300}", MediaType.APPLICATION_JSON));

        assertThat(tokens.token(TokenProvider.Who.LAB_ADMIN)).isEqualTo("abc");
        assertThat(tokens.token(TokenProvider.Who.LAB_ADMIN)).isEqualTo("abc");
        keycloak.verify();
    }

    @Test
    void shouldRefreshShortlyBeforeExpiry() {
        keycloak.expect(requestTo("http://keycloak/token"))
                .andRespond(withSuccess("{\"access_token\":\"first\",\"expires_in\":300}", MediaType.APPLICATION_JSON));
        keycloak.expect(requestTo("http://keycloak/token"))
                .andRespond(withSuccess("{\"access_token\":\"second\",\"expires_in\":300}", MediaType.APPLICATION_JSON));

        assertThat(tokens.token(TokenProvider.Who.USER)).isEqualTo("first");
        clock.advance(Duration.ofSeconds(271));
        assertThat(tokens.token(TokenProvider.Who.USER)).isEqualTo("second");
        keycloak.verify();
    }

    static LabConsoleProperties properties() {
        return new LabConsoleProperties(
                "http://gateway", "http://service",
                new LabConsoleProperties.Keycloak("http://keycloak/token", "localhost:8081", "finflow-lab",
                        "demo-user", "demo-user", "lab-admin", "lab-admin"),
                "http://toxiproxy", "http://fake-bank", "http://grafana", "admin", "admin", "http://localhost:3000",
                "http://prometheus", "http://loki", "http://tempo", "whsec_test", "bank_test",
                Duration.ofSeconds(5));
    }

    static final class MutableClock extends Clock {
        private Instant now;

        MutableClock(Instant now) {
            this.now = now;
        }

        void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
