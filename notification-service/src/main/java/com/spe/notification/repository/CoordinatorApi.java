package com.spe.notification.repository;

import com.spe.notification.exceptions.UnavailableException;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Raw calls to the Coordinator's storage API. Every HTTP status comes back as a Reply (no
 * exceptions for 404/409/503); StorageRepository decides what each one means. Only a call that
 * gets no answer at all (connection refused, timeout) throws, as UnavailableException.
 */
@Component
public class CoordinatorApi {

    /** A status code and the raw JSON body. */
    public record Reply(int status, byte[] body) {}

    private final RestClient http;

    public CoordinatorApi(RestClient coordinatorRestClient) {
        this.http = coordinatorRestClient;
    }

    /** GET /internal/data/{key} */
    public Reply get(String key) {
        return call(() -> http.get().uri("/internal/data/{key}", key)
                .retrieve().onStatus(s -> true, (req, res) -> { }).toEntity(byte[].class));
    }

    /** PUT /internal/data/{key} {value, indexes, expectedVersion} */
    public Reply put(String key, Map<String, Object> value, Map<String, Object> indexes, long expectedVersion) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("value", value);
        body.put("indexes", indexes);
        body.put("expectedVersion", expectedVersion);
        return call(() -> http.put().uri("/internal/data/{key}", key)
                .contentType(MediaType.APPLICATION_JSON).body(body)
                .retrieve().onStatus(s -> true, (req, res) -> { }).toEntity(byte[].class));
    }

    /** POST /internal/query {filter, limit} */
    public Reply query(Map<String, Object> filter, int limit) {
        Map<String, Object> body = Map.of("filter", filter, "limit", limit);
        return call(() -> http.post().uri("/internal/query")
                .contentType(MediaType.APPLICATION_JSON).body(body)
                .retrieve().onStatus(s -> true, (req, res) -> { }).toEntity(byte[].class));
    }

    private interface Call {
        ResponseEntity<byte[]> run();
    }

    private static Reply call(Call c) {
        try {
            ResponseEntity<byte[]> res = c.run();
            byte[] body = res.getBody() == null ? new byte[0] : res.getBody();
            return new Reply(res.getStatusCode().value(), body);
        } catch (RestClientException e) {
            throw new UnavailableException("storage unreachable");
        }
    }
}
