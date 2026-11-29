package com.spe.resource.services.domain;

import com.spe.resource.models.storage.StorageKey;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * Builds storage keys (C2). The middle part is what the Coordinator hashes to pick a shard:
 * resources and organisations use their home cell (so they are stored by region), everything else
 * the first 8 hex characters of its own UUID (so load spreads evenly). Keys never change.
 */
public final class Keys {

    private static final Set<String> GEO_SHARDED = Set.of("resource", "organisation");

    private Keys() {}

    /** A new key, e.g. "resource:tdr1w:3f2a…" or "user:3f2a9c1e:3f2a9c1e-…". */
    public static String newKey(String collection, String homeCell) {
        String uuid = UUID.randomUUID().toString();
        if (GEO_SHARDED.contains(collection)) {
            if (homeCell == null || homeCell.isEmpty()) {
                throw new IllegalArgumentException(collection + " keys need a home cell");
            }
            return collection + ":" + homeCell + ":" + uuid;
        }
        return collection + ":" + uuid.substring(0, 8) + ":" + uuid;
    }

    /**
     * The key of an email's claim record: "email:{h[0:8]}:{h}" with h = sha256 of the lower-cased
     * email. Deterministic, so every registration with that email races for the same record.
     */
    public static String emailClaim(String email) {
        String h = sha256Hex(email.trim().toLowerCase(Locale.ROOT));
        return "email:" + h.substring(0, 8) + ":" + h;
    }

    /** "user", "volunteer", "organisation", ... from a key. */
    public static String collectionOf(String key) {
        return StorageKey.parse(key).collection();
    }

    private static String sha256Hex(String s) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(d);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e); // every JVM has SHA-256
        }
    }
}
