package com.spe.notification.support;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

/** A real HTTP client reading an SSE stream line by line, like a browser's EventSource. */
public class SseClient implements AutoCloseable {

    /** One SSE event: its name ("message" if none) and data line. */
    public record Event(String name, String data) {}

    private final BlockingQueue<String> lines = new LinkedBlockingQueue<>();
    private final CountDownLatch ended = new CountDownLatch(1);
    private final CompletableFuture<HttpResponse<Stream<String>>> response;

    public SseClient(String url) {
        this(url, null);
    }

    public SseClient(String url, String bearer) {
        HttpRequest.Builder req = HttpRequest.newBuilder(URI.create(url)).header("Accept", "text/event-stream");
        if (bearer != null) {
            req.header("Authorization", bearer);
        }
        response = HttpClient.newHttpClient().sendAsync(req.build(), HttpResponse.BodyHandlers.ofLines());
        response.thenAccept(r -> Thread.ofVirtual().start(() -> {
            try {
                r.body().forEach(lines::add);
            } catch (RuntimeException e) {
                // cancelled by close()
            } finally {
                ended.countDown();
            }
        }));
    }

    public int status() throws Exception {
        return response.get(5, TimeUnit.SECONDS).statusCode();
    }

    /** The next event (comments skipped), or fails after {@code timeout}. */
    public Event next(Duration timeout) throws Exception {
        String name = "message";
        String data = null;
        long deadline = System.nanoTime() + timeout.toNanos();
        while (true) {
            String line = lines.poll(Math.max(1, deadline - System.nanoTime()), TimeUnit.NANOSECONDS);
            if (line == null) {
                throw new AssertionError("no SSE event within " + timeout);
            }
            if (line.isEmpty()) {
                if (data != null) {
                    return new Event(name, data);
                }
                name = "message";
            } else if (line.startsWith("event:")) {
                name = line.substring(6).trim();
            } else if (line.startsWith("data:")) {
                data = line.substring(5).trim();
            }
        }
    }

    public Event next() throws Exception {
        return next(Duration.ofSeconds(5));
    }

    /** Whether a ": keep-alive" comment arrives within {@code timeout}. */
    public boolean sawKeepAlive(Duration timeout) throws Exception {
        long deadline = System.nanoTime() + timeout.toNanos();
        String line;
        while ((line = lines.poll(Math.max(1, deadline - System.nanoTime()), TimeUnit.NANOSECONDS)) != null) {
            if (line.startsWith(":")) {
                return true;
            }
        }
        return false;
    }

    /** Whether the server ended the stream within {@code timeout}. */
    public boolean endedWithin(Duration timeout) throws InterruptedException {
        return ended.await(timeout.toMillis(), TimeUnit.MILLISECONDS);
    }

    @Override
    public void close() {
        response.cancel(true);
        response.thenAccept(r -> r.body().close());
    }
}
