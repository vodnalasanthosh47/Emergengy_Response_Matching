package com.spe.notification.models.storage;

import java.time.Instant;

/**
 * A record as read from storage: the domain value plus the wrapper fields services need.
 * {@code version} is what the next update must send as expectedVersion.
 */
public record Stored<T>(String key, T value, long version, Instant updatedAt) {}
