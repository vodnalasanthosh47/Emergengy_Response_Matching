package com.spe.notification.services;

import static org.assertj.core.api.Assertions.assertThat;

import com.spe.notification.services.streams.Subscriptions;
import com.spe.notification.support.RecordingBindings;
import org.junit.jupiter.api.Test;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

class SubscriptionsTest {

    final RecordingBindings bindings = new RecordingBindings();
    final Subscriptions<String> subs = new Subscriptions<>(bindings, "notif.p", "notification.exchange", k -> "notify." + k);

    @Test
    void bindsOnFirstAndUnbindsOnLast() {
        SseEmitter a = new SseEmitter(), b = new SseEmitter();
        subs.add("user.1", a);
        subs.add("user.1", b);
        subs.remove("user.1", a);
        subs.remove("user.1", a); // twice: completion and error both report it
        assertThat(bindings.ops("notify.user.1")).containsExactly("bind");
        subs.remove("user.1", b);
        assertThat(bindings.ops("notify.user.1")).containsExactly("bind", "unbind");
        assertThat(subs.keys()).isEmpty();
    }

    @Test
    void rebindsEveryConnectedKey() {
        subs.add("user.1", new SseEmitter());
        subs.add("volunteer.2", new SseEmitter());
        bindings.calls.clear();
        subs.rebindAll();
        assertThat(bindings.calls).extracting(RecordingBindings.Call::routingKey)
                .containsExactlyInAnyOrder("notify.user.1", "notify.volunteer.2");
    }
}
