package com.spe.notification.repository;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.spe.notification.config.AppProperties;
import com.spe.notification.exceptions.AlreadyExistsException;
import com.spe.notification.exceptions.NotFoundException;
import com.spe.notification.exceptions.UnavailableException;
import com.spe.notification.models.storage.QueryResult;
import com.spe.notification.models.storage.Stored;
import com.spe.notification.models.storage.Updated;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.json.JsonMapper;

/**
 * The storage client (C4): every read and write of a record goes through here, to the Coordinator.
 *
 * <p>Writes are optimistic: an update reads the record, applies a change, and writes it back only
 * if the version is still the one it read (like JPA's @Version). On a conflict it re-reads and
 * re-applies the change. A 503 (shard failing over) is retried with backoff. Every write gets its
 * indexes rebuilt from the value, so the two never drift apart.
 */
@Repository
public class StorageRepository {

    /** The Coordinator's record and query bodies. Unknown fields (indexes, deleted) are ignored. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record RawDoc(String key, Map<String, Object> value, long version, Instant updatedAt) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record RawQuery(List<RawDoc> docs, boolean partial, boolean truncated) {}

    private final CoordinatorApi api;
    private final JsonMapper json;
    private final IndexBuilder indexes;
    private final int casRetries;
    private final Duration backoff;

    public StorageRepository(CoordinatorApi api, JsonMapper json, IndexBuilder indexes, AppProperties props) {
        this.api = api;
        this.json = json;
        this.indexes = indexes;
        this.casRetries = props.storage().casRetries();
        this.backoff = props.storage().retryBackoff();
    }

    /** Reads one record. NotFoundException if it does not exist. */
    public <T> Stored<T> get(String key, Class<T> type) {
        CoordinatorApi.Reply r = api.get(key);
        return switch (r.status()) {
            case 200 -> toStored(r, type);
            case 404 -> throw new NotFoundException("not found: " + key);
            case 503 -> throw new UnavailableException("storage unavailable");
            default -> throw unexpected("get", r);
        };
    }

    /**
     * Creates a record (expectedVersion 0). AlreadyExistsException if the key is taken. If an
     * earlier attempt got a 503 but had in fact landed, the retry sees 409: the record is read back,
     * and if it is exactly ours (version 1, same value) it is returned as created.
     */
    public <T> Stored<T> create(String key, T value) {
        Map<String, Object> v = toMap(value);
        @SuppressWarnings("unchecked")
        Class<T> type = (Class<T>) value.getClass();
        for (int attempt = 1; attempt <= casRetries; attempt++) {
            CoordinatorApi.Reply r = api.put(key, v, indexes.build(key, v), 0);
            switch (r.status()) {
                case 200 -> {
                    return toStored(r, type);
                }
                case 409 -> {
                    if (attempt > 1) {
                        Stored<Map> existing = get(key, Map.class);
                        if (existing.version() == 1 && existing.value().equals(v)) {
                            return get(key, type);
                        }
                    }
                    throw new AlreadyExistsException("already exists: " + key);
                }
                case 503 -> sleep(attempt);
                default -> throw unexpected("create", r);
            }
        }
        throw new UnavailableException("storage unavailable");
    }

    /**
     * Read-modify-write. {@code mutate} gets a fresh copy of the current value and returns the new
     * value, or Optional.empty() if its change is already there (then nothing is written). It may
     * run several times, so it must only depend on the value it is given. Anything it throws (e.g.
     * a 409 "capacity in use") aborts the update without writing.
     */
    public <T> Updated<T> update(String key, Class<T> type, Function<T, Optional<T>> mutate) {
        for (int attempt = 1; attempt <= casRetries; attempt++) {
            Stored<T> current = get(key, type);
            Optional<T> next = mutate.apply(current.value());
            if (next.isEmpty()) {
                return new Updated<>(current, false);
            }
            Map<String, Object> v = toMap(next.get());
            CoordinatorApi.Reply r = api.put(key, v, indexes.build(key, v), current.version());
            switch (r.status()) {
                case 200 -> {
                    return new Updated<>(toStored(r, type), true);
                }
                case 409 -> { } // someone else wrote first: re-read and re-apply
                case 404 -> throw new NotFoundException("not found: " + key);
                case 503 -> sleep(attempt);
                default -> throw unexpected("update", r);
            }
        }
        throw new UnavailableException("storage busy, try again");
    }

    /** Searches every relevant shard. The limit applies per shard. */
    public <T> QueryResult<T> query(Map<String, Object> filter, int limit, Class<T> type) {
        CoordinatorApi.Reply r = api.query(filter, limit);
        if (r.status() == 503) {
            throw new UnavailableException("storage unavailable");
        }
        if (r.status() != 200) {
            throw unexpected("query", r);
        }
        RawQuery q = json.readValue(r.body(), RawQuery.class);
        List<Stored<T>> docs = q.docs().stream().map(d -> convert(d, type)).toList();
        return new QueryResult<>(docs, q.partial(), q.truncated());
    }

    private <T> Stored<T> toStored(CoordinatorApi.Reply r, Class<T> type) {
        return convert(json.readValue(r.body(), RawDoc.class), type);
    }

    private <T> Stored<T> convert(RawDoc d, Class<T> type) {
        return new Stored<>(d.key(), json.convertValue(d.value(), type), d.version(), d.updatedAt());
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> toMap(Object value) {
        return json.convertValue(value, Map.class);
    }

    /** 100 ms, 200 ms, 400 ms, ... (with the default backoff), capped at 2 s. */
    private void sleep(int attempt) {
        long ms = Math.min(backoff.toMillis() << (attempt - 1), 2000);
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new UnavailableException("interrupted");
        }
    }

    private static IllegalStateException unexpected(String op, CoordinatorApi.Reply r) {
        return new IllegalStateException(op + ": coordinator answered " + r.status() + ": " + new String(r.body()));
    }
}
