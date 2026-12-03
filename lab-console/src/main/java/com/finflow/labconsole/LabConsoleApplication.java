package com.finflow.labconsole;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@ConfigurationPropertiesScan
@EnableScheduling
public class LabConsoleApplication {

    public static void main(String[] args) {
        // Tokens must carry the issuer the services expect (the host name a
        // browser uses for Keycloak), so the token request sets the Host
        // header, which the JDK HTTP client treats as restricted.
        System.setProperty("jdk.httpclient.allowRestrictedHeaders", "host");
        SpringApplication.run(LabConsoleApplication.class, args);
    }
}
