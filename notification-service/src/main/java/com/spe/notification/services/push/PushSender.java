package com.spe.notification.services.push;

import java.util.Map;

/** Sends one push notification to a device (FCM, APNs, ...). Throws on provider errors. */
public interface PushSender {

    void send(String pushToken, String title, Map<String, Object> data);
}
