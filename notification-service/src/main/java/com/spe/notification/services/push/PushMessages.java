package com.spe.notification.services.push;

import java.util.Map;

/** The text shown in a push notification for each event. */
public final class PushMessages {

    private static final Map<String, String> TITLES = Map.ofEntries(
            Map.entry("TASK_ASSIGNED", "New task near you"),
            Map.entry("PICKUP_SCHEDULED", "A volunteer is coming to collect supplies"),
            Map.entry("BOOKING_HELD", "A shelter booking was made"),
            Map.entry("MATCHED", "We found help for your request"),
            Map.entry("SEARCH_WIDENED", "We're searching a wider area"),
            Map.entry("UNFULFILLED", "We couldn't find help in time"),
            Map.entry("ACCEPTED", "Your request was accepted"),
            Map.entry("PICKUP_CONFIRMED", "Supplies were picked up"),
            Map.entry("EN_ROUTE", "Help is on the way"),
            Map.entry("COMPLETED", "Request completed"),
            Map.entry("REQUEST_CANCELLED", "A request was cancelled"),
            Map.entry("TASK_WITHDRAWN", "The volunteer dropped out; searching again"),
            Map.entry("OVERDUE", "A delivery is running late"),
            Map.entry("BOOKING_EXPIRED", "A shelter booking expired"),
            Map.entry("GUEST_CHECKED_OUT", "A guest checked out; their beds are free again"),
            Map.entry("CHECKED_OUT_BY_SHELTER", "The shelter checked you out"));

    private PushMessages() {}

    public static String title(String event) {
        return TITLES.getOrDefault(event, "ReliefLink update");
    }
}
