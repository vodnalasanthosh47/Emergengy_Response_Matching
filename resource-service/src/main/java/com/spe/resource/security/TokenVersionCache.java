package com.spe.resource.security;

import com.spe.resource.config.AppProperties;
import com.spe.resource.repository.StorageRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/**
 * Each account's tokenVersion, read from storage and trusted for TOKEN_CACHE_TTL (60 s). Without
 * the cache every request would cost a storage read. The price: after a password change, another
 * replica may accept an old token for up to 60 s. This replica learns at once (remember).
 */
@Component
public class TokenVersionCache implements TokenVersions {

    private record Entry(long version, Instant expires) {}

    private final Map<String, Entry> cache = new ConcurrentHashMap<>();
    private final StorageRepository storage;
    private final Clock clock;
    private final Duration ttl;

    public TokenVersionCache(StorageRepository storage, Clock clock, AppProperties props) {
        this.storage = storage;
        this.clock = clock;
        this.ttl = props.jwt().tokenCacheTtl();
    }

    @Override
    public long current(String accountId) {
        Entry e = cache.get(accountId);
        if (e != null && clock.instant().isBefore(e.expires())) {
            return e.version();
        }
        Object v = storage.get(accountId, Map.class).value().get("tokenVersion");
        long version = v instanceof Number n ? n.longValue() : 0;
        remember(accountId, version);
        return version;
    }

    @Override
    public void remember(String accountId, long tokenVersion) {
        cache.put(accountId, new Entry(tokenVersion, clock.instant().plus(ttl)));
    }
}
