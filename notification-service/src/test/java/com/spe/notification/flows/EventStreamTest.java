package com.spe.notification.flows;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.spe.notification.messaging.BrokerRecovery;
import com.spe.notification.models.messages.Notification;
import com.spe.notification.security.AuthUser;
import com.spe.notification.security.StreamTickets;
import com.spe.notification.services.EventStreamService;
import com.spe.notification.services.StreamShutdown;
import com.spe.notification.support.LiveTest;
import com.spe.notification.support.SseClient;
import com.spe.notification.support.TestTokens;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** N1–N3: the event stream, its broker binding, delivery, push fallback and recovery. */
class EventStreamTest extends LiveTest {

    @Autowired EventStreamService events;
    @Autowired BrokerRecovery recovery;
    @Autowired StreamTickets tickets;
    @Autowired StreamShutdown shutdown;

    SseClient open(String accountId, String role) throws Exception {
        return new SseClient(url("/events?ticket=" + ticket(accountId, role, "events")));
    }

    static Notification note(String role, String id, String event) {
        return new Notification(role, id, event, Map.of("request_id", "request:ab12cd34:q1"), "2026-11-19T10:00:00Z");
    }

    @Test
    void opensWithResyncAndDeliversEvents() throws Exception {
        String vol = account("volunteer");
        try (SseClient stream = open(vol, "volunteer")) {
            assertThat(stream.next()).isEqualTo(new SseClient.Event("resync", "{}"));
            assertThat(BINDINGS.ops("notify.volunteer." + vol)).containsExactly("bind");
            assertThat(BINDINGS.queueBoundFor("notify.volunteer." + vol)).isEqualTo("notif.pod-1");

            events.deliver(note("volunteer", vol, "TASK_ASSIGNED"));

            SseClient.Event e = stream.next();
            assertThat(e.name()).isEqualTo("notification");
            assertThat(parse(e.data()).get("event").asString()).isEqualTo("TASK_ASSIGNED");
            assertThat(parse(e.data()).get("payload").get("request_id").asString()).isEqualTo("request:ab12cd34:q1");
            assertThat(BROKER.sent).isEmpty(); // delivered, so no push
        }
    }

    /** Two tabs share one binding; it goes when the last one closes. */
    @Test
    void bindsOncePerPersonAndUnbindsWhenTheLastStreamCloses() throws Exception {
        String user = account("user");
        SseClient a = open(user, "user");
        SseClient b = open(user, "user");
        a.next();
        b.next();
        events.deliver(note("user", user, "MATCHED"));
        assertThat(a.next().name()).isEqualTo("notification");
        assertThat(b.next().name()).isEqualTo("notification");
        assertThat(BINDINGS.ops("notify.user." + user)).containsExactly("bind");

        a.close();
        events.keepAlive(); // a write to the closed stream detects that it is gone
        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> {
            events.keepAlive();
            assertThat(events.connectedPeople()).isEqualTo(1);
        });
        assertThat(BINDINGS.ops("notify.user." + user)).containsExactly("bind");

        b.close();
        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> {
            events.keepAlive();
            assertThat(BINDINGS.ops("notify.user." + user)).containsExactly("bind", "unbind");
        });
    }

    @Test
    void eventsForNobodyHereGoToThePushFallback() {
        events.deliver(note("user", "user:aaaa1111:gone", "MATCHED"));
        assertThat(BROKER.to("notification.push")).singleElement().satisfies(s -> {
            assertThat(s.persistent()).isTrue();
            assertThat(s.body()).containsEntry("event", "MATCHED").containsEntry("recipientId", "user:aaaa1111:gone");
        });
    }

    /** After a broker outage: queues declared again, every binding restored, everyone resyncs. */
    @Test
    void recoveryRebindsAndResyncs() throws Exception {
        String org = account("organisation");
        try (SseClient stream = open(org, "organisation")) {
            stream.next();
            BINDINGS.calls.clear();

            recovery.rebuild();

            assertThat(BINDINGS.declared()).isTrue();
            assertThat(BINDINGS.ops("notify.organisation." + org)).containsExactly("bind");
            assertThat(stream.next().name()).isEqualTo("resync");
        }
    }

    @Test
    void keepAlivesFlow() throws Exception {
        String user = account("user");
        try (SseClient stream = open(user, "user")) {
            stream.next();
            assertThat(stream.sawKeepAlive(Duration.ofSeconds(3))).isTrue();
        }
    }

    @Test
    void refusesBadTickets() throws Exception {
        String vol = account("volunteer");
        try (SseClient none = new SseClient(url("/events"));
             SseClient garbage = new SseClient(url("/events?ticket=garbage"));
             SseClient wrongScope = new SseClient(url("/events?ticket=" + ticket(vol, "volunteer", "gps")))) {
            assertThat(List.of(none.status(), garbage.status(), wrongScope.status())).containsOnly(401);
        }
        assertThat(BINDINGS.binds()).isEmpty();
    }

    @Test
    void expiredTicketsAreRefused() throws Exception {
        String user = account("user");
        String ticket = ticket(user, "user", "events");
        CLOCK.advance(Duration.ofSeconds(31));
        try (SseClient s = new SseClient(url("/events?ticket=" + ticket))) {
            assertThat(s.status()).isEqualTo(401);
        }
    }

    /** On shutdown every stream ends at once (apps reconnect elsewhere) and its binding goes. */
    @Test
    void shutdownEndsStreamsImmediately() throws Exception {
        String user = account("user");
        try (SseClient stream = open(user, "user")) {
            stream.next();
            shutdown.closeStreams();
            assertThat(stream.endedWithin(Duration.ofSeconds(3))).isTrue();
            await().atMost(Duration.ofSeconds(3)).untilAsserted(() ->
                    assertThat(BINDINGS.ops("notify.user." + user)).containsExactly("bind", "unbind"));
        }
    }

    /** Native apps can send their login token instead of a ticket. */
    @Test
    void acceptsALoginTokenInTheHeader() throws Exception {
        String user = account("user");
        try (SseClient s = new SseClient(url("/events"), TestTokens.bearer(user, "user"))) {
            assertThat(s.next().name()).isEqualTo("resync");
        }
    }

    /** A password change after the ticket was issued stops new streams. */
    @Test
    void revokedTicketsCannotOpenStreams() throws Exception {
        String user = account("user", Map.of("tokenVersion", 2));
        String oldTicket = tickets.issue(new AuthUser(user, "user", 1), "events"); // as if issued before the change
        try (SseClient s = new SseClient(url("/events?ticket=" + oldTicket))) {
            assertThat(s.status()).isEqualTo(401);
        }
    }
}
