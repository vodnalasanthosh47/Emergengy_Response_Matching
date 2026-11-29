package com.spe.matching.services.domain;

import com.spe.matching.models.storage.StorageKey;

/** Reads storage keys (C2): "collection:routingToken:id". */
public final class Keys {

    private Keys() {}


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
