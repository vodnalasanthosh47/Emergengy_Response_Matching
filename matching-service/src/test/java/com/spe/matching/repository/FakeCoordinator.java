package com.spe.matching.repository;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.function.Supplier;
import tools.jackson.databind.json.JsonMapper;

/**
 * A pretend Coordinator for tests: a real HTTP server holding records in a map, with the same
 * version check (a write lands only at the expected version, 0 = create). Tests can make it fail.
 */
public class FakeCoordinator implements AutoCloseable {

    public record Doc(long version, Map<String, Object> value, Map<String, Object> indexes, Instant updatedAt) {}

    public record Req(String method, String path, String token, String requestId, Map<String, Object> body) {}

    public final Map<String, Doc> docs = new ConcurrentHashMap<>();
    public final List<Req> requests = Collections.synchronizedList(new ArrayList<>());
    /** Statuses to answer next, without doing anything (e.g. 503 during a failover). */
    public final Deque<Integer> forced = new ConcurrentLinkedDeque<>();
    /** If set, the next write is applied but answered with 503, as if the reply got lost. */
    public volatile boolean landThen503;
    /** Runs before each write is checked: simulates another writer racing ours. */
    public volatile Runnable beforePut = () -> { };
    /** If set, the answer to every query. */
    public volatile Map<String, Object> queryReply;
    /** If set, queries say a shard was missing (partial). */
    public volatile boolean partialQueries;
    /** The time stamped on every write (tests share it with the app's clock). */
    public volatile Supplier<Instant> clock = () -> Instant.parse("2026-11-18T12:00:00Z");

    private final JsonMapper json = JsonMapper.builder().build();
    private final HttpServer server;

    public FakeCoordinator() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/internal/", this::handle);
        server.start();
    }

    public String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @Override
    public void close() {
        server.stop(0);
    }

    /** Someone else writes the record: a new value at the next version. */
    public void bump(String key, Map<String, Object> value) {
        long v = docs.containsKey(key) ? docs.get(key).version() : 0;
        docs.put(key, new Doc(v + 1, value, Map.of(), clock.get()));
    }

    @SuppressWarnings("unchecked")
    private void handle(HttpExchange ex) throws IOException {
        byte[] in = ex.getRequestBody().readAllBytes();
        Map<String, Object> body = in.length == 0 ? null : json.readValue(in, Map.class);
        String path = ex.getRequestURI().getPath();
        requests.add(new Req(ex.getRequestMethod(), path, ex.getRequestHeaders().getFirst("X-Internal-Token"),
                ex.getRequestHeaders().getFirst("X-Request-Id"), body));

        Integer f = forced.poll();
        if (f != null) {
            reply(ex, f, Map.of("error", "forced"));
            return;
        }
        if (path.equals("/internal/query")) {
            Map<String, Object> filter = (Map<String, Object>) body.get("filter");
            reply(ex, 200, queryReply != null ? queryReply
                    : Map.of("docs", docs.keySet().stream().sorted().filter(k -> matches(k, filter)).map(this::render).toList(),
                            "partial", partialQueries, "truncated", false));
            return;
        }
        String key = path.substring("/internal/data/".length());
        if (ex.getRequestMethod().equals("GET")) {
            if (docs.containsKey(key)) {
                reply(ex, 200, render(key));
            } else {
                reply(ex, 404, Map.of("error", "not found"));
            }
            return;
        }

        beforePut.run();
        long expected = ((Number) body.get("expectedVersion")).longValue();
        long current = docs.containsKey(key) ? docs.get(key).version() : 0;
        if (expected != current) {
            reply(ex, 409, Map.of("error", "conflict"));
            return;
        }
        docs.put(key, new Doc(current + 1, (Map<String, Object>) body.get("value"), (Map<String, Object>) body.get("indexes"), clock.get()));
        if (landThen503) {
            landThen503 = false;
            reply(ex, 503, Map.of("error", "shard unavailable"));
            return;
        }
        reply(ex, 200, render(key));
    }

    /** Equality and $in / $gt / $gte on "indexes.<field>", and updatedAt {$lt, $gt}, like a real storage node. */
    @SuppressWarnings("unchecked")
    private boolean matches(String key, Map<String, Object> filter) {
        Doc doc = docs.get(key);
        Map<String, Object> idx = doc.indexes() == null ? Map.of() : doc.indexes();
        Object lt = filter.get("updatedAt") instanceof Map<?, ?> m ? m.get("$lt") : null;
        if (lt != null && !doc.updatedAt().isBefore(Instant.parse((String) lt))) {
            return false;
        }
        Object gt = filter.get("updatedAt") instanceof Map<?, ?> m ? m.get("$gt") : null;
        if (gt != null && !doc.updatedAt().isAfter(Instant.parse((String) gt))) {
            return false;
        }
        for (Map.Entry<String, Object> f : filter.entrySet()) {
            if (!f.getKey().startsWith("indexes.")) {
                continue;
            }
            Object actual = idx.get(f.getKey().substring(8));
            if (f.getValue() instanceof Map<?, ?> ops) {
                for (Map.Entry<?, ?> op : ops.entrySet()) {
                    if (!holds((String) op.getKey(), actual, op.getValue())) {
                        return false;
                    }
                }
            } else if (!f.getValue().equals(actual)) {
                return false;
            }
        }
        return true;
    }

    private static boolean holds(String op, Object actual, Object expected) {
        return switch (op) {
            case "$in" -> ((java.util.Collection<?>) expected).contains(actual);
            case "$gt" -> actual instanceof Number a && a.doubleValue() > ((Number) expected).doubleValue();
            case "$gte" -> actual instanceof Number a && a.doubleValue() >= ((Number) expected).doubleValue();
            case "$lt" -> actual instanceof Number a && a.doubleValue() < ((Number) expected).doubleValue();
            default -> throw new IllegalArgumentException("unsupported operator " + op);
        };
    }

    private Map<String, Object> render(String key) {
        Doc d = docs.get(key);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("key", key);
        out.put("value", d.value());
        out.put("indexes", d.indexes());
        out.put("version", d.version());
        out.put("updatedAt", d.updatedAt().toString());
        out.put("deleted", false);
        return out;
    }

    private void reply(HttpExchange ex, int status, Object body) throws IOException {
        byte[] out = json.writeValueAsBytes(body);
        ex.getResponseHeaders().set("Content-Type", "application/json");
        ex.sendResponseHeaders(status, out.length);
        ex.getResponseBody().write(out);
        ex.close();
    }
}
