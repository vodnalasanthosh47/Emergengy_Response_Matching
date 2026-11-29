package com.spe.notification.support;

import com.spe.notification.messaging.BrokerBindings;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Stands in for the broker's bindings: records every bind and unbind, in order. */
public class RecordingBindings implements BrokerBindings {

    public record Call(String op, String queue, String exchange, String routingKey) {}

    public final List<Call> calls = Collections.synchronizedList(new ArrayList<>());

    @Override
    public void bind(String queue, String exchange, String routingKey) {
        calls.add(new Call("bind", queue, exchange, routingKey));
    }

    @Override
    public void unbind(String queue, String exchange, String routingKey) {
        calls.add(new Call("unbind", queue, exchange, routingKey));
    }

    @Override
    public void declarePodQueues() {
        calls.add(new Call("declare", null, null, null));
    }

    public List<String> ops(String routingKey) {
        synchronized (calls) {
            return calls.stream().filter(c -> routingKey.equals(c.routingKey())).map(Call::op).toList();
        }
    }

    /** The queue bound for this routing key (the first bind). */
    public String queueBoundFor(String routingKey) {
        synchronized (calls) {
            return calls.stream().filter(c -> c.op().equals("bind") && routingKey.equals(c.routingKey()))
                    .findFirst().map(Call::queue).orElse(null);
        }
    }

    /**
     * Binds recorded so far. Tests share one app, so a stream left over from an earlier test may
     * still unbind while a later one runs; tests therefore look at binds or at their own keys.
     */
    public List<Call> binds() {
        synchronized (calls) {
            return calls.stream().filter(c -> c.op().equals("bind")).toList();
        }
    }

    public boolean declared() {
        synchronized (calls) {
            return calls.stream().anyMatch(c -> c.op().equals("declare"));
        }
    }
}
