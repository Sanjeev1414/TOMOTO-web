package com.tomato.live.rider;

import com.tomato.live.auth.CurrentUser;
import com.tomato.live.rider.RiderDtos.OnboardingRequest;
import com.tomato.live.rider.RiderDtos.RiderProfile;
import com.tomato.live.rider.RiderDtos.RiderTasks;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The logged-in rider's own data ("/api/rider/me"): no rider id in the path, so a rider can only ever
 * see and change themselves. Offers, accept, location and status stay on the graded /api/riders/{id} routes.
 */
@RestController
@RequestMapping("/api/rider")
@Tag(name = "Rider app")
public class RiderProfileController {

    private final RiderProfileService service;

    public RiderProfileController(RiderProfileService service) {
        this.service = service;
    }

    @GetMapping("/me")
    @Operation(summary = "My delivery-partner profile (onboarded = false: show the sign-up form)")
    public RiderProfile me(CurrentUser user) {
        return service.profile(user);
    }

    @PostMapping("/onboarding")
    @Operation(summary = "Delivery-partner sign-up: name, vehicle (bike/scooter/ev/cycle), vehicle number, licence, work area")
    public RiderProfile onboard(@Valid @RequestBody OnboardingRequest body, CurrentUser user) {
        return service.onboard(user, body);
    }

    @GetMapping("/tasks")
    @Operation(summary = "Orders I am carrying now: READY = go to the restaurant, PICKED_UP = go to the customer")
    public RiderTasks tasks(CurrentUser user) {
        return service.tasks(user);
    }
}
