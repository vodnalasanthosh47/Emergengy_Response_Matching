package com.spe.request.services.domain;

import com.spe.request.models.storage.StorageKey;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * Builds storage keys (C2). Requests are spread over shards by their own ID: the routing token is
 * the first 8 hex characters of their UUID. Keys never change.
 */
public final class Keys {

    private Keys() {}

    /** A new ID-hashed key, e.g. "request:3f2a9c1e:3f2a9c1e-…". */
    public static String newIdHashedKey(String collection) {
        String uuid = UUID.randomUUID().toString();
        return collection + ":" + uuid.substring(0, 8) + ":" + uuid;
    }

    /**
     * Like newIdHashedKey, but always the same key for the same seed: a record made on behalf of
     * another (a shelter booking's ride) can be created again after a crash without a duplicate.
     */
    public static String derivedIdHashedKey(String collection, String seed) {
        String uuid = UUID.nameUUIDFromBytes(seed.getBytes(StandardCharsets.UTF_8)).toString();
        return collection + ":" + uuid.substring(0, 8) + ":" + uuid;
    }

    /** "request", "resource", "volunteer", ... from a key. */
    public static String collectionOf(String key) {
        return StorageKey.parse(key).collection();
    }

    /** True if {@code key} is a well-formed key of {@code collection}. */
    public static boolean isKeyOf(String key, String collection) {
        try {
            return collectionOf(key).equals(collection);
        } catch (IllegalArgumentException e) {
            return false;
        }
    }
}
