package com.finflow.labconsole.client;

import com.finflow.labconsole.config.LabConsoleProperties;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;

import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Access tokens for the two lab users, from Keycloak's password grant on
 * the public finflow-lab client, cached until shortly before they expire.
 * {@link Who#USER} owns the accounts scenarios and traffic use;
 * {@link Who#LAB_ADMIN} switches breakpoints.
 */
@Component
public class TokenProvider {

    public enum Who { USER, LAB_ADMIN }

    private record Cached(String token, Instant refreshAt) {
    }

    private final RestClient keycloak;
    private final LabConsoleProperties.Keycloak settings;
    private final Clock clock;
    private final Map<Who, Cached> cache = new ConcurrentHashMap<>();

    @Autowired
    public TokenProvider(@Qualifier("keycloakRestClient") RestClient keycloak, LabConsoleProperties properties) {
        this(keycloak, properties, Clock.systemUTC());
    }

    TokenProvider(RestClient keycloak, LabConsoleProperties properties, Clock clock) {
        this.keycloak = keycloak;
        this.settings = properties.keycloak();
        this.clock = clock;
    }

    public String token(Who who) {
        Cached cached = cache.get(who);
        if (cached != null && clock.instant().isBefore(cached.refreshAt())) {
            return cached.token();
        }
        Cached fresh = request(who);
        cache.put(who, fresh);
        return fresh.token();
    }

    private Cached request(Who who) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "password");
        form.add("client_id", settings.clientId());
        form.add("username", who == Who.USER ? settings.userUsername() : settings.adminUsername());
        form.add("password", who == Who.USER ? settings.userPassword() : settings.adminPassword());

        JsonNode response = keycloak.post()
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .headers(headers -> {
                    if (settings.hostHeader() != null && !settings.hostHeader().isBlank()) {
                        headers.set(HttpHeaders.HOST, settings.hostHeader());
                    }
                })
                .body(form)
                .retrieve()
                .body(JsonNode.class);
        if (response == null || !response.hasNonNull("access_token")) {
            throw new IllegalStateException("Keycloak returned no access token for " + who);
        }
        long lifetime = response.path("expires_in").asLong(60);
        return new Cached(
                response.get("access_token").asString(),
                clock.instant().plusSeconds(Math.max(5, lifetime - 30)));
    }
}
