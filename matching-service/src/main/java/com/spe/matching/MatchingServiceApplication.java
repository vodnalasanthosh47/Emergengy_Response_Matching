package com.spe.matching;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * Matching Service: a RabbitMQ worker. It takes requests from matching.requests, finds resources
 * and a volunteer for each, reserves them and tells everyone involved. Stateless; it has no HTTP
 * API beyond health probes and talks to storage only through the Coordinator.
 */
@SpringBootApplication
@ConfigurationPropertiesScan
public class MatchingServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(MatchingServiceApplication.class, args);
    }
}
