package com.spe.resource.controllers;

import com.spe.resource.models.auth.AuthResponse;
import com.spe.resource.models.auth.ForgotPasswordRequest;
import com.spe.resource.models.auth.LoginRequest;
import com.spe.resource.models.auth.RegisterRequest;
import com.spe.resource.models.auth.ResetPasswordRequest;
import com.spe.resource.models.auth.ResetTokenResponse;
import com.spe.resource.models.auth.VerifyResetCodeRequest;
import com.spe.resource.services.AuthService;
import com.spe.resource.services.PasswordResetService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Public endpoints: create an account, log in, reset a forgotten password. */
@RestController
@RequestMapping("/auth")
public class AuthController {

    private final AuthService auth;
    private final PasswordResetService resets;

    public AuthController(AuthService auth, PasswordResetService resets) {
        this.auth = auth;
        this.resets = resets;
    }

    /** 201 {id, token}; 409 if the email is taken; 400 on invalid input. */
    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public AuthResponse register(@Valid @RequestBody RegisterRequest body) {
        return auth.register(body);
    }

    /** 200 {id, token}; 401 for an unknown email or a wrong password (same message for both). */
    @PostMapping("/login")
    public AuthResponse login(@Valid @RequestBody LoginRequest body) {
        return auth.login(body);
    }

    /** 202 whether or not the email has an account; a code is emailed if it does. 503 if the email could not be sent. */
    @PostMapping("/password/forgot")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public void forgot(@Valid @RequestBody ForgotPasswordRequest body) {
        resets.forgot(body.email());
    }

    /** 200 {resetToken} for the right code; 400 for a wrong or expired one. */
    @PostMapping("/password/verify")
    public ResetTokenResponse verify(@Valid @RequestBody VerifyResetCodeRequest body) {
        return new ResetTokenResponse(resets.verify(body.email(), body.code()));
    }

    /** 200 {id, token}: the new password is set and every older login token is revoked. */
    @PostMapping("/password/reset")
    public AuthResponse reset(@Valid @RequestBody ResetPasswordRequest body) {
        return resets.reset(body.resetToken(), body.newPassword());
    }
}
