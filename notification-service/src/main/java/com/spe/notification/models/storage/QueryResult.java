package com.spe.notification.models.storage;

import java.util.List;

/**
 * The answer to a query across shards.
 *
 * @param partial   a shard could not answer, so matching records may be missing
 * @param truncated a shard returned the limit, so there may be more
 */
public record QueryResult<T>(List<Stored<T>> docs, boolean partial, boolean truncated) {}
