package com.spe.notification.services;

import static org.assertj.core.api.Assertions.assertThat;

import com.spe.notification.models.messages.Notification;
import com.spe.notification.services.push.PushService;
import com.spe.notification.support.LiveTest;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** N4: one push per event for people with no open stream; never an OTP. */
class PushServiceTest extends LiveTest {

    @Autowired PushService push;

    Notification note(String recipient, Map<String, Object> payload) {
        return new Notification("volunteer", recipient, "TASK_ASSIGNED", payload, "2026-11-19T10:00:00Z");
    }

    @Test
    void sendsOnePushWithoutSecrets() {
        String vol = account("volunteer", Map.of("pushToken", "device-token-123"));
        push.handle(note(vol, Map.of("request_id", "request:ab12cd34:q1", "pickup_otp", "246810")));

        assertThat(PUSH.pushes).singleElement().satisfies(p -> {
            assertThat(p.token()).isEqualTo("device-token-123");
            assertThat(p.title()).isEqualTo("New task near you");
            assertThat(p.data()).containsEntry("event", "TASK_ASSIGNED").containsEntry("request_id", "request:ab12cd34:q1")
                    .doesNotContainKey("pickup_otp");
        });
    }

    @Test
    void nothingToDoWithoutADeviceOrAccount() {
        push.handle(note(account("volunteer"), Map.of()));                 // no pushToken
        push.handle(note("volunteer:00000000:gone", Map.of()));            // deleted account
        push.handle(note("request:ab12cd34:q1", Map.of()));                // not an account at all
        push.handle(note(null, Map.of()));
        assertThat(PUSH.pushes).isEmpty();
    }

    @Test
    void providerErrorsAreSwallowed() {
        String vol = account("volunteer", Map.of("pushToken", "device-token-123"));
        PUSH.failing = true;
        push.handle(note(vol, Map.of()));  // logged, not thrown
        assertThat(PUSH.pushes).isEmpty();
    }
}
