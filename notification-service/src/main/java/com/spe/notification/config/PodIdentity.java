package com.spe.notification.config;

import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * This replica's name (the pod's HOSTNAME in Kubernetes), used to name its own queues
 * notif.{podId} and track.{podId}. Outside Kubernetes a random name keeps two local runs apart.
 */
@Component
public class PodIdentity {

    private final String podId;

    public PodIdentity(AppProperties props) {
        String id = props.podId();
        this.podId = id == null || id.isBlank() ? "local-" + UUID.randomUUID().toString().substring(0, 8) : id;
    }

    public String id() {
        return podId;
    }

    public String eventsQueue() {
        return "notif." + podId;
    }

    public String trackingQueue() {
        return "track." + podId;
    }
}
