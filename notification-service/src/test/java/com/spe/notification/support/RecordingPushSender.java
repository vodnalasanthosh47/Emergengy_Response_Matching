package com.spe.notification.support;

import com.spe.notification.services.push.PushSender;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/** Stands in for the push provider. */
public class RecordingPushSender implements PushSender {

    public record Push(String token, String title, Map<String, Object> data) {}

    public final List<Push> pushes = Collections.synchronizedList(new ArrayList<>());
    public volatile boolean failing;

    @Override
    public void send(String pushToken, String title, Map<String, Object> data) {
        if (failing) {
            throw new IllegalStateException("provider down");
        }
        pushes.add(new Push(pushToken, title, data));
    }
}
