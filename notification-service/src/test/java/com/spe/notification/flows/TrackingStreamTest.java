package com.spe.notification.flows;

import static org.assertj.core.api.Assertions.assertThat;

import com.spe.notification.models.messages.TrackingFrame;
import com.spe.notification.services.TrackingService;
import com.spe.notification.support.LiveTest;
import com.spe.notification.support.SseClient;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** N6: a user following their request live. */
class TrackingStreamTest extends LiveTest {

    @Autowired TrackingService tracking;

    @Test
    void theOwnerSeesTheVolunteerMove() throws Exception {
        String user = account("user");
        String req = request(user);
        try (SseClient stream = new SseClient(url("/tracking/" + req + "/stream?ticket=" + ticket(user, "user", "tracking:" + req)))) {
            assertThat(stream.status()).isEqualTo(200);
            assertThat(BINDINGS.ops("tracking." + req)).containsExactly("bind");
            assertThat(BINDINGS.queueBoundFor("tracking." + req)).isEqualTo("track.pod-1");

            tracking.deliver(new TrackingFrame("volunteer:bbbb2222:v1", req, 12.98, 77.6, Instant.parse("2026-11-19T10:00:05Z")));

            SseClient.Event e = stream.next();
            assertThat(e.name()).isEqualTo("message");
            assertThat(parse(e.data()).get("lat").asDouble()).isEqualTo(12.98);
            assertThat(parse(e.data()).get("lng").asDouble()).isEqualTo(77.6);
            assertThat(parse(e.data()).has("volunteer_id")).isFalse(); // only the position goes to the user
        }
    }

    /** A ticket opens only the request it names. */
    @Test
    void aTicketForOneRequestDoesNotOpenAnother() throws Exception {
        String user = account("user");
        String mine = request(user);
        String theirs = request(account("user"));
        String ticket = ticket(user, "user", "tracking:" + mine);
        try (SseClient s = new SseClient(url("/tracking/" + theirs + "/stream?ticket=" + ticket))) {
            assertThat(s.status()).isEqualTo(401);
        }
        assertThat(BINDINGS.binds()).isEmpty();
    }

    /** Ownership is checked again when the stream opens (the request could have changed hands). */
    @Test
    void ownershipIsCheckedWhenTheStreamOpens() throws Exception {
        String user = account("user");
        String req = request(user);
        String ticket = ticket(user, "user", "tracking:" + req);
        put(req, new java.util.LinkedHashMap<>(java.util.Map.of("request_id", req, "user_id", "user:other:1")));
        try (SseClient s = new SseClient(url("/tracking/" + req + "/stream?ticket=" + ticket))) {
            assertThat(s.status()).isEqualTo(403);
        }
    }
}
