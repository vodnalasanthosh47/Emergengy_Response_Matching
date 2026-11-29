package com.spe.notification.models.storage;

/**
 * A storage key, "collection:routingToken:id" (C2). The Coordinator routes on the token only.
 * Resources and organisations use their homeCell as token; everything else an ID or hash prefix.
 */
public record StorageKey(String collection, String token, String id) {

    /** Parses a key, or throws IllegalArgumentException if it does not have three parts. */
    public static StorageKey parse(String key) {
        String[] parts = key == null ? new String[0] : key.split(":", 3);
        if (parts.length != 3 || parts[0].isEmpty() || parts[1].isEmpty() || parts[2].isEmpty()) {
            throw new IllegalArgumentException("bad storage key: " + key);
        }
        return new StorageKey(parts[0], parts[1], parts[2]);
    }

    @Override
    public String toString() {
        return collection + ":" + token + ":" + id;
    }
}
