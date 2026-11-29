package com.spe.notification.flows;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.spe.notification.messaging.BrokerStatus;
import com.spe.notification.services.domain.Geohash;
import com.spe.notification.support.LiveTest;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.net.http.WebSocketHandshakeException;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** N5 and N7: the volunteer's GPS socket, live forwarding, and position snapshots. */
class GpsSocketTest extends LiveTest {

    @Autowired BrokerStatus broker;

    String volunteer;
    String task;

    @BeforeEach
    void volunteerWithATask() {
        broker.set(true);
        task = request(account("user"));
        volunteer = account("volunteer", Map.of("active_request_ids", List.of(task), "available_status", "AVAILABLE"));
    }

    @AfterEach
    void brokerBack() {
        broker.set(true);
    }

    WebSocket connect(String ticket) {
        return HttpClient.newHttpClient().newWebSocketBuilder()
                .buildAsync(URI.create("ws://localhost:" + port + "/tracking/ws?ticket=" + ticket), new WebSocket.Listener() { })
                .join();
    }

    void send(WebSocket ws, String frame) throws Exception {
        ws.sendText(frame, true).get(5, TimeUnit.SECONDS);
    }

    @Test
    void framesForAnActiveTaskGoToLiveTracking() throws Exception {
        WebSocket ws = connect(ticket(volunteer, "volunteer", "gps"));
        send(ws, "{\"request_id\":\"" + task + "\",\"lat\":12.98,\"lng\":77.6}");

        await().atMost(Duration.ofSeconds(5)).until(() -> !BROKER.to("tracking." + task).isEmpty());
        assertThat(BROKER.to("tracking." + task)).singleElement().satisfies(s -> {
            assertThat(s.exchange()).isEqualTo("live_tracking.exchange");
            assertThat(s.persistent()).isFalse();
            assertThat(s.body()).containsEntry("volunteer_id", volunteer).containsEntry("lat", 12.98);
        });
        ws.sendClose(WebSocket.NORMAL_CLOSURE, "done").join();
    }

    /** Nobody can put a fake position on a delivery that is not theirs. */
    @Test
    void framesForOtherRequestsAreNotForwarded() throws Exception {
        String other = request(account("user"));
        WebSocket ws = connect(ticket(volunteer, "volunteer", "gps"));
        send(ws, "{\"request_id\":\"" + other + "\",\"lat\":12.98,\"lng\":77.6}");
        send(ws, "{\"request_id\":\"" + task + "\",\"lat\":12.98,\"lng\":77.6}"); // marks when the first was handled
        await().atMost(Duration.ofSeconds(5)).until(() -> !BROKER.to("tracking." + task).isEmpty());
        assertThat(BROKER.to("tracking." + other)).isEmpty();
    }

    /** An offer the volunteer has not accepted yet: the requester must not see them. */
    @Test
    void framesForAnUnacceptedOfferAreNotForwarded() throws Exception {
        String offer = request(account("user"));
        Map<String, Object> o = new java.util.LinkedHashMap<>(stored(offer));
        o.put("status", "MATCHED");
        put(offer, o);
        Map<String, Object> v = new java.util.LinkedHashMap<>(stored(volunteer));
        v.put("active_request_ids", List.of(task, offer));
        put(volunteer, v);

        WebSocket ws = connect(ticket(volunteer, "volunteer", "gps"));
        send(ws, "{\"request_id\":\"" + offer + "\",\"lat\":12.98,\"lng\":77.6}");
        send(ws, "{\"request_id\":\"" + task + "\",\"lat\":12.98,\"lng\":77.6}"); // marks when the first was handled
        await().atMost(Duration.ofSeconds(5)).until(() -> !BROKER.to("tracking." + task).isEmpty());
        assertThat(BROKER.to("tracking." + offer)).isEmpty();
    }

    /** A task assigned after the socket opened is picked up on its first frame. */
    @Test
    void newlyAssignedTasksAreRecognised() throws Exception {
        WebSocket ws = connect(ticket(volunteer, "volunteer", "gps"));
        String newTask = request(account("user"));
        Map<String, Object> v = new java.util.LinkedHashMap<>(stored(volunteer));
        v.put("active_request_ids", List.of(task, newTask));
        put(volunteer, v);
        send(ws, "{\"request_id\":\"" + newTask + "\",\"lat\":12.98,\"lng\":77.6}");
        await().atMost(Duration.ofSeconds(5)).until(() -> !BROKER.to("tracking." + newTask).isEmpty());
    }

    /** Every frame may save the position, at most once a minute; the index moves with it. */
    @Test
    void positionsAreSavedAtMostOncePerMinute() throws Exception {
        WebSocket ws = connect(ticket(volunteer, "volunteer", "gps"));
        send(ws, "{\"lat\":13.0827,\"lng\":80.2707}"); // idle, on duty

        await().atMost(Duration.ofSeconds(5)).until(() -> stored(volunteer).containsKey("current_location"));
        @SuppressWarnings("unchecked")
        Map<String, Object> loc = (Map<String, Object>) stored(volunteer).get("current_location");
        String cell = Geohash.encode(13.0827, 80.2707);
        assertThat(loc).containsEntry("lat", 13.0827).containsEntry("geoCell", cell).containsKey("reportedAt");
        assertThat(COORD.docs.get(volunteer).indexes()).containsEntry("geoCell", cell); // matching now finds them there
        assertThat(stored(volunteer)).containsEntry("available_status", "AVAILABLE"); // other fields untouched
        long version = COORD.docs.get(volunteer).version();

        send(ws, "{\"lat\":13.1,\"lng\":80.3}");
        send(ws, "{\"request_id\":\"" + task + "\",\"lat\":13.1,\"lng\":80.3}");
        await().atMost(Duration.ofSeconds(5)).until(() -> !BROKER.to("tracking." + task).isEmpty());
        assertThat(COORD.docs.get(volunteer).version()).isEqualTo(version); // throttled

        CLOCK.advance(Duration.ofSeconds(61));
        send(ws, "{\"lat\":13.2,\"lng\":80.4}");
        await().atMost(Duration.ofSeconds(5)).until(() -> COORD.docs.get(volunteer).version() > version);
    }

    @Test
    void framesAreDroppedWhileTheBrokerIsDown() throws Exception {
        broker.set(false);
        WebSocket ws = connect(ticket(volunteer, "volunteer", "gps"));
        send(ws, "{\"request_id\":\"" + task + "\",\"lat\":12.98,\"lng\":77.6}");
        await().atMost(Duration.ofSeconds(5)).until(() -> stored(volunteer).containsKey("current_location")); // still snapshots
        assertThat(BROKER.to("tracking." + task)).isEmpty();
    }

    @Test
    void junkFramesAreIgnored() throws Exception {
        WebSocket ws = connect(ticket(volunteer, "volunteer", "gps"));
        send(ws, "not json");
        send(ws, "{\"lat\":200,\"lng\":0}");
        send(ws, "{\"request_id\":\"" + task + "\",\"lat\":12.98,\"lng\":77.6}");
        await().atMost(Duration.ofSeconds(5)).until(() -> !BROKER.to("tracking." + task).isEmpty());
        assertThat(BROKER.sent).hasSize(1);
        assertThat(ws.isInputClosed()).isFalse();
    }

    @Test
    void onlyVolunteersWithAGpsTicketMayConnect() throws Exception {
        String user = account("user");
        assertThat(handshakeStatus(ticket(user, "user", "events"))).isEqualTo(401); // wrong scope
        assertThat(handshakeStatus("garbage")).isEqualTo(401);
        assertThat(handshakeStatus(ticket(volunteer, "volunteer", "events"))).isEqualTo(401);
    }

    private int handshakeStatus(String ticket) {
        try {
            connect(ticket);
            return 101;
        } catch (CompletionException e) {
            return e.getCause() instanceof WebSocketHandshakeException h ? h.getResponse().statusCode() : -1;
        }
    }
}
