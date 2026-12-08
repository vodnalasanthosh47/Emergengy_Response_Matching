package com.spe.notification.flows;

import static org.assertj.core.api.Assertions.assertThat;

import com.spe.notification.support.LiveTest;
import com.spe.notification.support.TestTokens;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;

/** N8 POST /events/ticket: which scopes each role may get. */
class TicketTest extends LiveTest {

    @Test
    void anyoneGetsAnEventsTicket() throws Exception {
        for (String role : new String[] {"user", "volunteer", "organisation"}) {
            String id = account(role);
            HttpResponse<String> res = postTicket(TestTokens.bearer(id, role), "events");
            assertThat(res.statusCode()).isEqualTo(200);
            assertThat(parse(res.body()).get("expiresIn").asInt()).isEqualTo(30);
            assertThat(parse(res.body()).get("ticket").asString()).isNotBlank();
        }
    }

    @Test
    void gpsIsForVolunteersOnly() throws Exception {
        String vol = account("volunteer");
        String user = account("user");
        assertThat(postTicket(TestTokens.bearer(vol, "volunteer"), "gps").statusCode()).isEqualTo(200);
        assertThat(postTicket(TestTokens.bearer(user, "user"), "gps").statusCode()).isEqualTo(403);
    }

    @Test
    void trackingIsForTheRequestsOwnerOnly() throws Exception {
        String owner = account("user");
        String other = account("user");
        String vol = account("volunteer");
        String req = request(owner);
        assertThat(postTicket(TestTokens.bearer(owner, "user"), "tracking:" + req).statusCode()).isEqualTo(200);
        assertThat(postTicket(TestTokens.bearer(other, "user"), "tracking:" + req).statusCode()).isEqualTo(403);
        assertThat(postTicket(TestTokens.bearer(vol, "volunteer"), "tracking:" + req).statusCode()).isEqualTo(403);
        assertThat(postTicket(TestTokens.bearer(owner, "user"), "tracking:request:00000000:gone").statusCode()).isEqualTo(404);
        assertThat(postTicket(TestTokens.bearer(owner, "user"), "tracking:" + other).statusCode()).isEqualTo(404); // not a request
    }

    @Test
    void refusesUnknownScopesAndBadCredentials() throws Exception {
        String user = account("user");
        HttpResponse<String> unknown = postTicket(TestTokens.bearer(user, "user"), "everything");
        assertThat(unknown.statusCode()).isEqualTo(400);
        assertThat(parse(unknown.body()).get("error").asString()).isEqualTo("Unknown scope: everything.");
        assertThat(postTicket(null, "events").statusCode()).isEqualTo(401);

        String ticket = ticket(user, "user", "events");
        assertThat(postTicket("Bearer " + ticket, "events").statusCode()).isEqualTo(401); // a ticket is not a login token
    }

    /** A password change (tokenVersion 2) revokes older tokens here too. */
    @Test
    void revokedTokensGetNoTickets() throws Exception {
        String user = account("user", java.util.Map.of("tokenVersion", 2));
        assertThat(postTicket(TestTokens.bearer(user, "user", 1), "events").statusCode()).isEqualTo(401);
        assertThat(postTicket(TestTokens.bearer(user, "user", 2), "events").statusCode()).isEqualTo(200);
    }
}
