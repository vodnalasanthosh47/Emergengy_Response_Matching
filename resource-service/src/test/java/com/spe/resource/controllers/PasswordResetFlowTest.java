package com.spe.resource.controllers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

/** Forgot password (R10): emailed code → reset token → new password. */
class PasswordResetFlowTest extends EndToEndTest {

    static final String EMAIL = "asha@example.com";

    ResultActions call(String path, String body) throws Exception {
        return mvc.perform(post("/auth/password/" + path).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    ResultActions forgot(String email) throws Exception {
        return call("forgot", "{\"email\":\"" + email + "\"}");
    }

    ResultActions verify(String code) throws Exception {
        return call("verify", "{\"email\":\"" + EMAIL + "\",\"code\":\"" + code + "\"}");
    }

    ResultActions reset(String token, String password) throws Exception {
        return call("reset", "{\"resetToken\":\"" + token + "\",\"newPassword\":\"" + password + "\"}");
    }

    ResultActions login(String password) throws Exception {
        return mvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + EMAIL + "\",\"password\":\"" + password + "\"}"));
    }

    String resetToken() throws Exception {
        forgot(EMAIL).andExpect(status().isAccepted());
        return body(verify(mailer.lastCode()).andExpect(status().isOk())).get("resetToken").asString();
    }

    /** Moves the stored code's clock: as if it had been sent {@code seconds} earlier. */
    @SuppressWarnings("unchecked")
    void ageCode(String accountId, long seconds) {
        Map<String, Object> v = new LinkedHashMap<>(coord.docs.get(accountId).value());
        Map<String, Object> r = new LinkedHashMap<>((Map<String, Object>) v.get("passwordReset"));
        r.put("sentAt", Instant.parse((String) r.get("sentAt")).minusSeconds(seconds).toString());
        r.put("expiresAt", Instant.parse((String) r.get("expiresAt")).minusSeconds(seconds).toString());
        v.put("passwordReset", r);
        coord.bump(accountId, v);
    }

    @Test
    @SuppressWarnings("unchecked")
    void theWholeFlowSetsANewPasswordAndLogsOutOldSessions() throws Exception {
        Account asha = newAccount("user", EMAIL, "");

        forgot(" Asha@Example.com ").andExpect(status().isAccepted());
        assertThat(mailer.sent).singleElement().satisfies(m -> {
            assertThat(m.to()).isEqualTo(EMAIL);
            assertThat(m.body()).contains("Hi Asha").contains("expires in 10 minutes");
        });
        String code = mailer.lastCode();
        assertThat((Map<String, Object>) coord.docs.get(asha.id()).value().get("passwordReset"))
                .doesNotContainValue(code); // only a hash is stored

        String token = body(verify(code).andExpect(status().isOk())).get("resetToken").asString();
        String fresh = body(reset(token, "new secret pass").andExpect(status().isOk()).andExpect(jsonPath("$.id").value(asha.id())))
                .get("token").asString();

        login("correct horse").andExpect(status().isUnauthorized());
        login("new secret pass").andExpect(status().isOk());
        mvc.perform(get("/me").header("Authorization", asha.bearer())).andExpect(status().isUnauthorized());
        mvc.perform(get("/me").header("Authorization", "Bearer " + fresh)).andExpect(status().isOk())
                .andExpect(jsonPath("$.passwordReset").doesNotExist());
    }

    @Test
    void unknownEmailsLookTheSame() throws Exception {
        forgot("nobody@example.com").andExpect(status().isAccepted());
        assertThat(mailer.sent).isEmpty();
        call("verify", "{\"email\":\"nobody@example.com\",\"code\":\"123456\"}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Invalid or expired code."));
    }

    @Test
    void aNewCodeOnlyAfterAMinute() throws Exception {
        Account asha = newAccount("volunteer", EMAIL, ",\"totalCapacity\":40");
        forgot(EMAIL);
        forgot(EMAIL).andExpect(status().isAccepted());
        assertThat(mailer.sent).hasSize(1);

        ageCode(asha.id(), 61);
        String first = mailer.lastCode();
        forgot(EMAIL);
        assertThat(mailer.sent).hasSize(2);
        if (!first.equals(mailer.lastCode())) {
            verify(first).andExpect(status().isBadRequest()); // the older code was replaced
        }
    }

    @Test
    void fiveWrongGuessesCancelTheCode() throws Exception {
        newAccount("user", EMAIL, "");
        forgot(EMAIL);
        String code = mailer.lastCode();
        String wrong = code.equals("000000") ? "111111" : "000000";
        for (int i = 0; i < 5; i++) {
            verify(wrong).andExpect(status().isBadRequest());
        }
        verify(code).andExpect(status().isBadRequest()); // too late: the code is gone
    }

    @Test
    void aCodeWorksOnce() throws Exception {
        newAccount("user", EMAIL, "");
        forgot(EMAIL);
        String code = mailer.lastCode();
        verify(code).andExpect(status().isOk());
        verify(code).andExpect(status().isBadRequest());
    }

    @Test
    void aCodeExpiresAfterTenMinutes() throws Exception {
        Account asha = newAccount("user", EMAIL, "");
        forgot(EMAIL);
        ageCode(asha.id(), 10 * 60);
        verify(mailer.lastCode()).andExpect(status().isBadRequest());
        verify("12a456").andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").value("Code must be 6 digits."));
    }

    @Test
    void aResetTokenWorksOnceAndIsNotALoginToken() throws Exception {
        newAccount("organisation", EMAIL, "");
        String token = resetToken();

        mvc.perform(get("/me").header("Authorization", "Bearer " + token)).andExpect(status().isUnauthorized());
        reset(token, "short").andExpect(status().isBadRequest());
        reset(token, "new secret pass").andExpect(status().isOk());
        reset(token, "another pass 1").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Reset link already used, start again."));
        reset("garbage", "another pass 1").andExpect(status().isBadRequest());
    }

    /** A login token must not pass as a reset token either. */
    @Test
    void loginTokensCannotResetPasswords() throws Exception {
        Account asha = newAccount("user", EMAIL, "");
        reset(asha.token(), "new secret pass").andExpect(status().isBadRequest());
    }

    @Test
    void mailServerDownIsA503() throws Exception {
        newAccount("user", EMAIL, "");
        mailer.down = true;
        forgot(EMAIL).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.error").value("ReliefLink is temporarily unavailable. Please try again in a moment."));
    }
}
