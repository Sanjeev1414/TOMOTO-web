package com.tomato.live.profile;

import com.tomato.live.auth.CurrentUser;
import com.tomato.live.auth.Role;
import com.tomato.live.common.ApiException;
import com.tomato.live.common.GeoPoint;
import com.tomato.live.profile.DeliveryAreas.Area;
import com.tomato.live.profile.ProfileDtos.Address;
import com.tomato.live.profile.ProfileDtos.Profile;
import com.tomato.live.profile.ProfileDtos.ProfileInput;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;
import java.util.Map;

@Service
public class ProfileService {

    private final ProfileRepository profiles;

    public ProfileService(ProfileRepository profiles) {
        this.profiles = profiles;
    }

    public Profile get(CurrentUser user) {
        return profiles.find(user.id())
                .orElseThrow(() -> ApiException.unauthorized("INVALID_TOKEN", "Account no longer exists"));
    }

    @Transactional
    public Profile update(CurrentUser user, ProfileInput in) {
        if (!user.is(Role.CUSTOMER)) {
            throw ApiException.forbidden("Only customers have a delivery profile");
        }
        Area area = DeliveryAreas.find(in.address().area()).orElseThrow(() -> new ApiException(
                org.springframework.http.HttpStatus.BAD_REQUEST, "UNKNOWN_AREA", "We do not deliver to that area yet",
                Map.of("areas", DeliveryAreas.all().stream().map(Area::name).toList())));
        GeoPoint point = new GeoPoint(area.lat(), area.lng());
        if (in.address().lat() != null && in.address().lng() != null) {
            GeoPoint gps = new GeoPoint(in.address().lat(), in.address().lng());
            if (!DeliveryAreas.inServiceArea(gps)) {
                throw ApiException.badRequest("OUTSIDE_SERVICE_AREA", "That location is outside our delivery area");
            }
            point = gps; // precise phone location wins over the area centre
        }
        String label = in.address().label() == null ? "Home" : in.address().label();
        String email = in.email() == null || in.email().isBlank() ? null : in.email().trim().toLowerCase(Locale.ROOT);
        try {
            profiles.save(user.id(), in.name().trim(), email,
                    new Address(label, in.address().line().trim(), area.name(), point.lat(), point.lng()),
                    in.foodPref() == null ? "ANY" : in.foodPref());
        } catch (DuplicateKeyException e) {
            throw ApiException.conflict("EMAIL_TAKEN", "Another account already uses this email");
        }
        return get(user);
    }
}
