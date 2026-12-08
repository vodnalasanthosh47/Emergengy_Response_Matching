package com.spe.request.flows;

import static org.assertj.core.api.Assertions.assertThat;

import com.spe.request.services.maintenance.MaintenanceService;
import com.spe.request.support.EndToEndTest;
import com.spe.request.support.Fixtures.Account;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** Q14: each maintenance step, driven by moving the clock forward. */
class MaintenanceTest extends EndToEndTest {

    @Autowired MaintenanceService maintenance;

    Account user, volunteer, org;
    String resource;

    @BeforeEach
    void people() {
        user = fx.user();
        volunteer = fx.volunteer(40);
        org = fx.organisation();
        resource = fx.resource(org, "WATER", 100);
    }

    String matched() throws Exception {
        String id = createRequest(user, water(20));
        fx.match(id, volunteer, 20, Map.of(resource, 20.0));
        BROKER.reset();
        return id;
    }

    void later(Duration d) {
        CLOCK.advance(d);
        maintenance.runOnce();
    }

    void assertReleased(String id) {
        assertThat(stored(id)).containsEntry("status", "PENDING").containsEntry("allocations", List.of());
        assertThat(stored(resource)).containsEntry("quantityAvailable", 100.0);
        assertThat(stored(volunteer.id())).containsEntry("currentCapacity", 40.0);
    }

    /** Saved while the broker was down: published once it is older than SWEEP_AGE (10 min). */
    @Test
    void lostPublishIsRedone() throws Exception {
        BROKER.down = true;
        String id = createRequest(user, water(5));
        BROKER.down = false;

        later(Duration.ofMinutes(5));
        assertThat(BROKER.created()).isEmpty(); // may still be in a matching retry queue
        later(Duration.ofMinutes(6));
        assertThat(BROKER.created()).containsExactly(id);
    }

    @Test
    void unacceptedOfferTimesOut() throws Exception {
        String id = matched();
        later(Duration.ofMinutes(9));
        assertThat(stored(id)).containsEntry("status", "MATCHED"); // not yet

        later(Duration.ofMinutes(2));
        assertReleased(id);
        assertThat(stored(id)).containsEntry("rejected_volunteer_ids", List.of(volunteer.id()));
        assertThat(BROKER.created()).containsExactly(id);

        later(Duration.ofMinutes(20)); // idempotent: nothing more happens
        assertThat(BROKER.notified("TASK_WITHDRAWN")).hasSize(3);
    }

    @Test
    void acceptedButNeverPickedUpTimesOut() throws Exception {
        String id = matched();
        postAs(volunteer, "/requests/" + id + "/respond", "{\"action\":\"ACCEPT\"}");
        later(Duration.ofMinutes(119));
        assertThat(stored(id)).containsEntry("status", "ACCEPTED");
        later(Duration.ofMinutes(2));
        assertReleased(id);
    }

    @Test
    void overdueDeliveryIsFlaggedOnce() throws Exception {
        String id = matched();
        fx.patch(id, Map.of("status", "IN_TRANSIT", "inTransitAt", CLOCK.instant().toString()));
        later(Duration.ofHours(6).plusMinutes(1));
        assertThat(stored(id)).containsEntry("overdue", true).containsEntry("status", "IN_TRANSIT");
        assertThat(BROKER.notified("OVERDUE")).containsExactlyInAnyOrder(
                "notify.user." + user.id(), "notify.volunteer." + volunteer.id());

        later(Duration.ofHours(1));
        assertThat(BROKER.notified("OVERDUE")).hasSize(2);
    }

    /** Nobody checked in within 12 h: the booking expires and the beds go back. */
    @Test
    void shelterBookingExpires() throws Exception {
        String shelter = fx.resource(org, "SHELTER", 10);
        String id = createRequest(user, """
                {"type":"SHELTER","quantityRequired":2,"measuringMetric":"beds","lat":12.97,"lng":77.59}""");
        fx.match(id, null, 0, Map.of(shelter, 2.0));

        later(Duration.ofHours(12).plusMinutes(1));
        assertThat(stored(id)).containsEntry("status", "CANCELLED").containsEntry("releasePending", false);
        assertThat(stored(shelter)).containsEntry("quantityAvailable", 10.0);
        assertThat(BROKER.notified("BOOKING_EXPIRED")).contains("notify.user." + user.id(), "notify.organisation." + org.id());
    }

    /** A crash left the request in REQUEUING: maintenance finishes the requeue. */
    @Test
    void interruptedRequeueIsFinished() throws Exception {
        String id = matched();
        fx.patch(id, Map.of("status", "REQUEUING", "rejected_volunteer_ids", List.of(volunteer.id())));
        later(Duration.ofMinutes(2));
        assertReleased(id);
        assertThat(BROKER.created()).containsExactly(id);
    }

    /** A crash left a cancelled request unsettled: maintenance gives the stock back. */
    @Test
    void pendingSettlementIsFinished() throws Exception {
        String id = matched();
        fx.patch(id, Map.of("status", "CANCELLED", "releasePending", true));
        later(Duration.ofMinutes(2));
        assertThat(stored(id)).containsEntry("releasePending", false);
        assertThat(stored(resource)).containsEntry("quantityAvailable", 100.0);
        assertThat(stored(volunteer.id())).containsEntry("currentCapacity", 40.0);
    }

    /** A crash between "checked out" and "beds back": maintenance gives the beds back. */
    @Test
    void pendingCheckoutIsFinished() throws Exception {
        String shelter = fx.resource(fx.organisation(), "SHELTER", 4);
        String id = createRequest(user, """
                {"type":"SHELTER","quantityRequired":3,"measuringMetric":"beds","lat":12.9716,"lng":77.5946}""");
        fx.patch(shelter, Map.of("quantityAvailable", 1.0, "occupants", Map.of(id, 3.0)));
        fx.patch(id, Map.of("status", "COMPLETED", "checkedOutAt", "2026-11-19T10:00:00Z", "checkoutPending", true,
                "allocations", List.of(Map.of("resource_id", shelter, "quantity", 3.0, "pickedUpAt", "2026-11-19T09:00:00Z"))));

        later(Duration.ofMinutes(2));

        assertThat(stored(id)).containsEntry("checkoutPending", false);
        assertThat(stored(shelter)).containsEntry("quantityAvailable", 4.0).containsEntry("occupants", Map.of());
    }
}
