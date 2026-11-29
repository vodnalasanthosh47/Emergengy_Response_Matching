package com.spe.resource.controllers;

import com.spe.resource.models.profile.DutyRequest;
import com.spe.resource.models.profile.DutyResponse;
import com.spe.resource.models.profile.UpdateProfileRequest;
import com.spe.resource.security.AuthUser;
import com.spe.resource.services.ProfileService;
import jakarta.validation.Valid;
import java.util.Map;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The caller's own account. Any logged-in role; /me/duty is for volunteers (SecurityConfig). */
@RestController
@RequestMapping("/me")
public class ProfileController {

    private final ProfileService profiles;

    public ProfileController(ProfileService profiles) {
        this.profiles = profiles;
    }

    @GetMapping
    public Map<String, Object> view(@AuthenticationPrincipal Jwt jwt) {
        return profiles.view(AuthUser.from(jwt));
    }

    /** 200 with the updated account (and a new token after a password change). */
    @PutMapping
    public Map<String, Object> update(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody UpdateProfileRequest body) {
        return profiles.update(AuthUser.from(jwt), body);
    }

    @PutMapping("/duty")
    public DutyResponse duty(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody DutyRequest body) {
        return profiles.setDuty(AuthUser.from(jwt), body.onDuty());
    }
}
