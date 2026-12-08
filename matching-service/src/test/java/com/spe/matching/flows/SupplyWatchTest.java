package com.spe.matching.flows;

import static org.assertj.core.api.Assertions.assertThat;

import com.spe.matching.messaging.Queues;
import com.spe.matching.services.supply.SupplyWatch;
import com.spe.matching.support.MatchingFlowTest;
import java.time.Duration;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** New stock or volunteers near a waiting request send it back to matching at once, not after its retry delay. */
class SupplyWatchTest extends MatchingFlowTest {

    @Autowired SupplyWatch watch;

    /** A request that already failed once and is waiting out its delay. */
    private String waitingRequest(String type) {
        String req = world.request(type, 30);
        matching.process(req);
        assertThat(status(req)).isEqualTo("PENDING");
        BROKER.reset();
        CLOCK.advance(Duration.ofSeconds(1));
        return req;
    }

    @Test
    void newStockAndAVolunteerNearbyRequeueTheRequestAtOnce() {
        String req = waitingRequest("WATER");
        world.resource(ORG, "WATER", 100, 2, 0);
        world.volunteer("Ravi", 50, 0, 2, 0.5);

        assertThat(watch.runOnce()).isEqualTo(1);
        assertThat(BROKER.requeued()).containsExactly(req);

        matching.process(req); // what the re-queued message does
        assertThat(status(req)).isEqualTo("MATCHED");
    }

    @Test
    void theSameRequestIsRequeuedEarlyAtMostOncePerCooldown() {
        String req = waitingRequest("WATER");
        world.volunteer("Ravi", 50, 0, 2, 0.5);
        assertThat(watch.runOnce()).isEqualTo(1);

        CLOCK.advance(Duration.ofSeconds(5));
        world.volunteer("Asha", 50, 0, 3, 0.5);
        assertThat(watch.runOnce()).isZero(); // within the 15 s cooldown

        CLOCK.advance(Duration.ofSeconds(15));
        world.volunteer("Bala", 50, 0, 3, 0.7);
        assertThat(watch.runOnce()).isEqualTo(1);
        assertThat(BROKER.requeued()).containsExactly(req, req);
    }

    /**
     * A volunteer's GPS report re-queues the request; the stock it needs arrives during the
     * cooldown. That stock must still count once the cooldown is over, not be passed over.
     */
    @Test
    void supplyArrivingDuringTheCooldownIsNotLost() {
        String req = waitingRequest("WATER");
        world.volunteer("Ravi", 50, 0, 2, 0.5);
        assertThat(watch.runOnce()).isEqualTo(1); // the volunteer's report
        matching.process(req);                    // still no water
        BROKER.reset();

        CLOCK.advance(Duration.ofSeconds(5));
        world.resource(ORG, "WATER", 100, 2, 0);
        assertThat(watch.runOnce()).isZero();     // in its cooldown

        CLOCK.advance(Duration.ofSeconds(20));    // later passes, nothing new written meanwhile
        assertThat(watch.runOnce()).isEqualTo(1);
        assertThat(BROKER.requeued()).containsExactly(req);
        matching.process(req);
        assertThat(status(req)).isEqualTo("MATCHED");
    }

    @Test
    void supplyThatCannotHelpChangesNothing() {
        waitingRequest("WATER");
        String insulin = world.request("MEDICINE", 5);
        world.patch(insulin, Map.of("item", "insulin-glargine-100-iu-per-ml-pen"));
        world.request("TRANSPORT", 2); // a ride needs a driver, not stock
        CLOCK.advance(Duration.ofSeconds(1));

        world.resource(ORG, "FOOD", 100, 1, 0);                    // wrong type
        world.resource(ORG, "WATER", 100, 80, 0);                  // too far (≈80 km)
        String paracetamol = world.resource(ORG, "MEDICINE", 100, 1, 0);
        world.patch(paracetamol, Map.of("item", "paracetamol-500-mg-tablet")); // another medicine

        assertThat(watch.runOnce()).isZero();
        assertThat(BROKER.requeued()).isEmpty();
    }

    @Test
    void nothingWaitingMeansNoSupplySearch() {
        world.resource(ORG, "WATER", 100, 1, 0);
        long before = COORD.requests.size();

        assertThat(watch.runOnce()).isZero();
        assertThat(COORD.requests.size() - before).isEqualTo(1); // only the "who is waiting?" query
    }

    /** An early try that fails again does not add a second retry message: the one in flight is the next try. */
    @Test
    void anEarlyFailedTryKeepsOneRetryInFlight() {
        String req = world.request("WATER", 30);
        matching.process(req);
        assertThat(BROKER.toQueue(Queues.RETRY_30S)).hasSize(1);

        CLOCK.advance(Duration.ofSeconds(10));
        matching.process(req); // an early try (new supply that did not fit after all)
        assertThat(BROKER.toQueue(Queues.RETRY_30S)).hasSize(1);
        assertThat(world.value(req)).containsEntry("matchAttempts", 2);

        CLOCK.advance(Duration.ofSeconds(25)); // the retry message comes back
        matching.process(req);
        assertThat(BROKER.toQueue(Queues.RETRY_2M)).hasSize(1); // the third try's wait, and still one at a time
    }
}
