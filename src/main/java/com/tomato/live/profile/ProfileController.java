package com.tomato.live.profile;

import com.tomato.live.auth.CurrentUser;
import com.tomato.live.common.AppProperties;
import com.tomato.live.profile.DeliveryAreas.Area;
import com.tomato.live.profile.ProfileDtos.Profile;
import com.tomato.live.profile.ProfileDtos.ProfileInput;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@Tag(name = "Profile")
public class ProfileController {

    private final ProfileService profiles;
    private final AppProperties props;

    public ProfileController(ProfileService profiles, AppProperties props) {
        this.profiles = profiles;
        this.props = props;
    }

    @GetMapping("/api/me")
    @Operation(summary = "The logged-in user's profile. profile_complete=false -> the app shows the setup screen.")
    public Profile me(CurrentUser user) {
        if (user.isAdmin()) {
            return new Profile(user.id(), "admin", "Admin", null, props.adminEmail(), null, null, true);
        }
        return profiles.get(user);
    }

    @PutMapping("/api/me/profile")
    @Operation(summary = "Customer profile setup / edit: name, optional email, default delivery address, food preference")
    public Profile update(@Valid @RequestBody ProfileInput body, CurrentUser user) {
        return profiles.update(user, body);
    }

    @GetMapping("/api/areas")
    @Operation(summary = "Areas we deliver to (public)")
    public Map<String, List<Area>> areas() {
        return Map.of("areas", DeliveryAreas.all());
    }
}
