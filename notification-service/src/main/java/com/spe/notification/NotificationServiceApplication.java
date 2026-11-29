package com.spe.notification;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Notification Service: the live link to the apps. Event streams (SSE) for everyone, the
 * volunteers' GPS WebSocket, live tracking for users, the push fallback for people who are
 * offline, and the short-lived tickets that open those streams. Each replica holds its own
 * connections and binds its own RabbitMQ queues to the people connected to it.
 */
@SpringBootApplication
@ConfigurationPropertiesScan
@EnableScheduling
public class NotificationServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(NotificationServiceApplication.class, args);
    }
}
