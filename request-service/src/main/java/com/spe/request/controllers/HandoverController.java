package com.spe.request.controllers;

import com.spe.request.models.api.DeliveryOtpBody;
import com.spe.request.models.api.PickupBody;
import com.spe.request.models.api.StatusResponse;
import com.spe.request.security.AuthUser;
import com.spe.request.services.HandoverService;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The organisation's side: hand goods to a volunteer, check a user into a shelter. */
@RestController
@RequestMapping("/requests/{id}")
public class HandoverController {

    private final HandoverService handovers;

    public HandoverController(HandoverService handovers) {
        this.handovers = handovers;
    }

    /** {resource_id, pickup_otp}: the volunteer's code, entered by the organisation. */
    @PostMapping("/pickup")
    public StatusResponse pickup(@AuthenticationPrincipal Jwt jwt, @PathVariable String id, @Valid @RequestBody PickupBody body) {
        return handovers.pickup(AuthUser.from(jwt), id, body.resourceId(), body.pickupOtp());
    }

    /** {delivery_otp}: the user's code, entered by the shelter. */
    @PostMapping("/checkin")
    public StatusResponse checkin(@AuthenticationPrincipal Jwt jwt, @PathVariable String id, @Valid @RequestBody DeliveryOtpBody body) {
        return handovers.checkin(AuthUser.from(jwt), id, body.deliveryOtp());
    }
}
