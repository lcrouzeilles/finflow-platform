package com.finflow.labconsole.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * Where the console finds the lab stack. Defaults (application.properties)
 * are the Docker Compose service names; k8s/overlays/lab overrides the
 * browser-facing ones.
 *
 * @param gatewayUrl            the public API, used like a real client would
 * @param transactionServiceUrl the service itself, for the /lab control API
 * @param toxiproxyUrl          Toxiproxy's API, for network breakpoints
 * @param fakeBankUrl           WireMock admin API of the fake external bank
 * @param grafanaUrl            Grafana's API, for annotations
 * @param grafanaUser           Grafana user allowed to create annotations
 *                              (anonymous access is read-only)
 * @param grafanaPassword       its password
 * @param grafanaPublicUrl      Grafana as the browser reaches it, for embedded panels
 * @param prometheusUrl         Prometheus' query API, for the live pulse
 * @param lokiUrl               Loki's query API, for case 10
 * @param tempoUrl              Tempo's query API, for case 10
 * @param stripeWebhookSecret   signs the simulated Stripe webhooks that fund accounts
 * @param bankWebhookSecret     signs the simulated bank webhooks (case 8)
 * @param requestTimeout        read timeout of every call the console makes
 */
@ConfigurationProperties("lab")
public record LabConsoleProperties(
        String gatewayUrl,
        String transactionServiceUrl,
        Keycloak keycloak,
        String toxiproxyUrl,
        String fakeBankUrl,
        String grafanaUrl,
        String grafanaUser,
        String grafanaPassword,
        String grafanaPublicUrl,
        String prometheusUrl,
        String lokiUrl,
        String tempoUrl,
        String stripeWebhookSecret,
        String bankWebhookSecret,
        Duration requestTimeout
) {

    /**
     * @param tokenUrl   token endpoint on the internal network
     * @param hostHeader host the services expect in the token issuer
     */
    public record Keycloak(
            String tokenUrl,
            String hostHeader,
            String clientId,
            String userUsername,
            String userPassword,
            String adminUsername,
            String adminPassword
    ) {
    }
}
