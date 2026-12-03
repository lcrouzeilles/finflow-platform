package com.finflow.labconsole.config;

import io.micrometer.observation.ObservationRegistry;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Duration;

/**
 * One RestClient per lab component. Calls are observed, so the API calls a
 * scenario makes start traces that continue through the gateway and the
 * service into Tempo.
 */
@Configuration
public class HttpClientsConfig {

    private final LabConsoleProperties properties;
    private final ObservationRegistry observationRegistry;

    public HttpClientsConfig(LabConsoleProperties properties, ObservationRegistry observationRegistry) {
        this.properties = properties;
        this.observationRegistry = observationRegistry;
    }

    @Bean
    RestClient gatewayRestClient() {
        return client(properties.gatewayUrl());
    }

    @Bean
    RestClient transactionServiceRestClient() {
        return client(properties.transactionServiceUrl());
    }

    @Bean
    RestClient keycloakRestClient() {
        return client(properties.keycloak().tokenUrl());
    }

    @Bean
    RestClient toxiproxyRestClient() {
        return client(properties.toxiproxyUrl());
    }

    @Bean
    RestClient fakeBankRestClient() {
        return client(properties.fakeBankUrl());
    }

    @Bean
    RestClient grafanaRestClient() {
        return client(properties.grafanaUrl()).mutate()
                .defaultHeaders(h -> h.setBasicAuth(properties.grafanaUser(), properties.grafanaPassword()))
                .build();
    }

    @Bean
    RestClient prometheusRestClient() {
        return client(properties.prometheusUrl());
    }

    private RestClient client(String baseUrl) {
        // HTTP/1.1: the JDK client's cleartext HTTP/2 upgrade is reset by
        // Keycloak, and nothing here benefits from HTTP/2.
        HttpClient httpClient = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(3))
                .build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(httpClient);
        factory.setReadTimeout(properties.requestTimeout());
        return RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(factory)
                .observationRegistry(observationRegistry)
                .build();
    }
}
