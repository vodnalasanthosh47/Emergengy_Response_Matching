package com.spe.resource.models.accounts;

/** Place names people typed or picked: trimmed, at most 200 characters, blank means none. */
public final class Places {

    public static final int MAX_LENGTH = 200;

    private Places() {}

    public static String clean(String place) {
        if (place == null || place.isBlank()) {
            return null;
        }
        String s = place.strip();
        return s.length() <= MAX_LENGTH ? s : s.substring(0, MAX_LENGTH);
    }
}
