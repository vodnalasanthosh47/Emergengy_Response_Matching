package com.spe.request;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Request Service: the life of an emergency request, from creation to completion or cancellation.
 * Stateless; requests live in the storage cluster, work for the Matching Service goes out over
 * RabbitMQ, and a maintenance loop in every replica handles timeouts and interrupted work.
 */
@SpringBootApplication
@ConfigurationPropertiesScan
@EnableScheduling
public class RequestServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(RequestServiceApplication.class, args);
    }
}
