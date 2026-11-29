package com.spe.notification.messaging;

import com.spe.notification.services.EventStreamService;
import com.spe.notification.services.TrackingService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.connection.Connection;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.connection.ConnectionListener;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.stereotype.Component;

/**
 * Brings this replica back after a broker outage (N1 rebuildBindings). The exclusive per-pod
 * queues died with the old connection, so on every new connection: declare them again, bind
 * every connected person and every watched request, and tell everyone to resync (events published
 * meanwhile were lost). Runs off the connection's own thread.
 */
@Component
public class BrokerRecovery implements ConnectionListener, DisposableBean {

    private static final Logger log = LoggerFactory.getLogger(BrokerRecovery.class);

    private final BrokerBindings bindings;
    private final EventStreamService events;
    private final TrackingService tracking;
    private final BrokerStatus status;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> new Thread(r, "broker-recovery"));

    public BrokerRecovery(ConnectionFactory connections, BrokerBindings bindings, EventStreamService events,
                          TrackingService tracking, BrokerStatus status) {
        this.bindings = bindings;
        this.events = events;
        this.tracking = tracking;
        this.status = status;
        connections.addConnectionListener(this);
    }

    @Override
    public void onCreate(Connection connection) {
        status.set(true);
        worker.execute(this::rebuild);
    }

    @Override
    public void onClose(Connection connection) {
        status.set(false);
        log.warn("broker connection closed: streams stay open, events resume on reconnect");
    }

    /** Also called directly (tests, and anything that knows the bindings may be gone). */
    public void rebuild() {
        bindings.declarePodQueues();
        events.rebindAll();
        tracking.rebindAll();
        events.resyncAll();
        log.info("broker connected: {} people bound on this replica", events.connectedPeople());
    }

    @Override
    public void destroy() {
        worker.shutdownNow();
    }
}
