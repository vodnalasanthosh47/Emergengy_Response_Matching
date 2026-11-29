package com.spe.resource;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * Resource Service: accounts, login, profiles and resource inventory. Stateless; every record
 * lives in the storage cluster and is reached through the Coordinator.
 */
@SpringBootApplication
@ConfigurationPropertiesScan
public class ResourceServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(ResourceServiceApplication.class, args);
    }
}
