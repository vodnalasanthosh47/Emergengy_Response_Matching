package com.spe.matching;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Matching Service: a RabbitMQ worker. It takes requests from matching.requests, finds resources
 * and a volunteer for each, reserves them and tells everyone involved. Stateless; it has no HTTP
 * API beyond health probes and talks to storage only through the Coordinator. A scheduled
 * supply watch re-queues waiting requests as soon as new stock or volunteers appear near them.
 */
@SpringBootApplication
@ConfigurationPropertiesScan
@EnableScheduling
public class MatchingServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(MatchingServiceApplication.class, args);
    }
}
