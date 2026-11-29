package com.spe.notification.messaging;

import org.springframework.stereotype.Component;

/**
 * Whether the broker connection is up right now (C6 mq.up). GPS frames are dropped while it is
 * down instead of each one waiting for a connection timeout.
 */
@Component
public class BrokerStatus {

    private volatile boolean up;

    public boolean isUp() {
        return up;
    }

    public void set(boolean up) {
        this.up = up;
    }
}
