package com.finflow.apigateway.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
@EnableMethodSecurity
public class SecurityConfig {

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(session ->
                        session.sessionCreationPolicy(SessionCreationPolicy.STATELESS)
                )
                .authorizeHttpRequests(auth -> auth
                        // Liveness and readiness probes come without a token.
                        .requestMatchers("/actuator/health", "/actuator/health/**").permitAll()
                        // Scraped by Prometheus without a token. In containers the
                        // actuator listens on the unpublished management port only.
                        .requestMatchers(HttpMethod.GET, "/actuator/prometheus").permitAll()
                        // Stripe and bank webhooks carry a signature, not a JWT;
                        // the transaction service verifies it.
                        .requestMatchers(HttpMethod.POST, "/webhooks/stripe", "/webhooks/bank").permitAll()
                        .requestMatchers("/transfers/**", "/deposits/**", "/external-transfers/**")
                        .hasAnyRole("USER", "ADMIN")
                        .requestMatchers("/admin/**").hasRole("ADMIN")
                        .anyRequest().authenticated()
                )
                .oauth2ResourceServer(oauth2 ->
                        oauth2.jwt(jwt ->
                                jwt.jwtAuthenticationConverter(new KeycloakRoleConverter())
                        )
                );

        return http.build();
    }
}
