package com.spe.notification.security;

import com.spe.notification.exceptions.ApiException;
import com.spe.notification.exceptions.PublicError;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * Writes the standard error body from places GlobalExceptionHandler can't answer: the security
 * filters, which run before Spring MVC, and stream endpoints.
 */
@Component
public class JsonErrorWriter {

    private static final Logger log = LoggerFactory.getLogger(JsonErrorWriter.class);

    private final JsonMapper json;

    public JsonErrorWriter(JsonMapper json) {
        this.json = json;
    }

    public void write(HttpServletResponse response, ApiException e) throws IOException {
        if (e.getStatus().is5xxServerError()) {
            log.warn("{} {}", e.getStatus().value(), e.getMessage());
        }
        write(response, e.getStatus().value(), e.getPublicMessage());
    }

    public void write(HttpServletResponse response, int status, String message) throws IOException {
        response.setStatus(status);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.getOutputStream().write(json.writeValueAsBytes(PublicError.of(status, message)));
    }
}
