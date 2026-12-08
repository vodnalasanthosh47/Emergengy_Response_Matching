package com.spe.resource;

import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.spe.resource.exceptions.ApiException;
import com.spe.resource.security.JwtService;
import com.spe.resource.security.TokenVersions;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** Step 1: the app starts, health is up, errors become JSON, and every response has a request ID. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(SkeletonTest.ThrowingController.class) // nested test classes are not component-scanned
class SkeletonTest {

    @Autowired
    MockMvc mvc;
    @Autowired
    JwtService tokens;
    @MockitoBean
    TokenVersions versions; // every token counts as current; no storage needed

    /** The test endpoints sit behind auth like everything else. */
    String bearer() {
        return "Bearer " + tokens.issue("user:ab12cd34:u1", "user", 1);
    }

    /** A test-only controller that throws on demand. */
    @RestController
    static class ThrowingController {
        record Body(@NotBlank String name, @Email String email) {}

        @GetMapping("/test/throw/{status}")
        String fail(@PathVariable int status) {
            throw switch (status) {
                case 403 -> ApiException.forbidden("not yours");
                case 409 -> ApiException.conflict("email already registered");
                case 503 -> ApiException.unavailable("storage unavailable");
                default -> new IllegalStateException("secret internals");
            };
        }

        @PostMapping("/test/validate")
        String validate(@Valid @RequestBody Body body) {
            return "ok";
        }
    }

    @Test
    void healthProbesAreUp() throws Exception {
        mvc.perform(get("/actuator/health/liveness")).andExpect(status().isOk());
        mvc.perform(get("/actuator/health/readiness")).andExpect(status().isOk());
    }

    @Test
    void requestIdIsKeptOrGenerated() throws Exception {
        mvc.perform(get("/actuator/health").header("X-Request-Id", "abc-123"))
                .andExpect(header().string("X-Request-Id", "abc-123"));
        mvc.perform(get("/actuator/health"))
                .andExpect(header().string("X-Request-Id", matchesPattern("[0-9a-f-]{36}")));
    }

    @Test
    void apiExceptionsKeepTheirStatus() throws Exception {
        mvc.perform(get("/test/throw/403").header("Authorization", bearer()))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.error").value("Not yours."));
        mvc.perform(get("/test/throw/409").header("Authorization", bearer()))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CONFLICT"))
                .andExpect(jsonPath("$.error").value("Email already registered."));
    }

    @Test
    void serverSideFailuresNeverShowTheirCause() throws Exception {
        mvc.perform(get("/test/throw/503").header("Authorization", bearer()))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"))
                .andExpect(jsonPath("$.error").value("ReliefLink is temporarily unavailable. Please try again in a moment."));
    }

    @Test
    void unexpectedErrorsHideInternals() throws Exception {
        mvc.perform(get("/test/throw/500").header("Authorization", bearer()))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.error").value("Something went wrong on our side. Please try again."));
    }

    @Test
    void validationAndBadJsonAre400() throws Exception {
        mvc.perform(post("/test/validate").header("Authorization", bearer()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"\",\"email\":\"nope\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value(
                        "Email must be a well-formed email address; name must not be blank."));
        mvc.perform(post("/test/validate").header("Authorization", bearer()).contentType(MediaType.APPLICATION_JSON).content("{oops"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Invalid JSON body."));
    }

    @Test
    void unknownRouteIsJson404() throws Exception {
        mvc.perform(get("/nope").header("Authorization", bearer()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("No such endpoint."));
    }
}
