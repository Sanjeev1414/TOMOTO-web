package com.tomato.live.rider;

import com.tomato.live.auth.CurrentUser;
import com.tomato.live.auth.UserRepository;
import com.tomato.live.auth.UserRepository.UserRow;
import com.tomato.live.common.ApiException;
import com.tomato.live.profile.DeliveryAreas;
import com.tomato.live.profile.DeliveryAreas.Area;
import com.tomato.live.rider.RiderDtos.OnboardingRequest;
import com.tomato.live.rider.RiderDtos.RiderProfile;
import com.tomato.live.rider.RiderDtos.RiderTasks;
import com.tomato.live.rider.RiderProfileRepository.StoredProfile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Delivery-partner sign-up (after the first OTP login as a rider) and the rider's own screen data.
 * Capacity comes from the vehicle, decided by the server: a cycle carries 1 order, a motor vehicle 2.
 */
@Service
public class RiderProfileService {

    static final ZoneId INDIA = ZoneId.of("Asia/Kolkata");
    /** Indian registration number without spaces, e.g. KA01AB1234 or KA051234. */
    static final Pattern VEHICLE_NUMBER = Pattern.compile("[A-Z]{2}\\d{1,2}[A-Z]{0,3}\\d{4}");
    /** Indian driving licence without spaces or dashes: state (2 letters) + 13 digits, e.g. KA0120190001234. */
    static final Pattern LICENCE = Pattern.compile("[A-Z]{2}\\d{13}");

    private final RiderProfileRepository riders;
    private final UserRepository users;
    private final Clock clock;

    public RiderProfileService(RiderProfileRepository riders, UserRepository users, Clock clock) {
        this.riders = riders;
        this.users = users;
        this.clock = clock;
    }

    @Transactional
    public RiderProfile onboard(CurrentUser user, OnboardingRequest req) {
        String vehicle = req.vehicleType().trim().toUpperCase(Locale.ROOT);
        boolean cycle = vehicle.equals("CYCLE");
        String number = cycle ? null : normalized(req.vehicleNumber());
        String licence = cycle ? null : normalized(req.licenceNumber());
        if (!cycle && (number == null || !VEHICLE_NUMBER.matcher(number).matches())) {
            throw ApiException.badRequest("INVALID_VEHICLE_NUMBER", "Vehicle number should look like KA01AB1234");
        }
        if (!cycle && (licence == null || !LICENCE.matcher(licence).matches())) {
            throw ApiException.badRequest("INVALID_LICENCE", "Driving licence should look like KA0120190001234");
        }
        Area area = DeliveryAreas.find(req.workArea())
                .orElseThrow(() -> ApiException.badRequest("UNKNOWN_AREA", "We do not deliver in that area yet"));

        riders.insertRider(user.id(), cycle ? 1 : 2);
        if (!riders.insertProfile(user.id(), vehicle, number, licence, area.name())) {
            throw ApiException.conflict("ALREADY_ONBOARDED", "This delivery partner is already registered");
        }
        riders.updateUser(user.id(), req.name().trim(), area.lat(), area.lng());
        return profile(user);
    }

    public RiderProfile profile(CurrentUser user) {
        UserRow u = users.findById(user.id())
                .orElseThrow(() -> ApiException.notFound("RIDER_NOT_FOUND", "Rider not found"));
        Optional<StoredProfile> p = riders.find(user.id());
        Optional<Area> area = p.flatMap(s -> DeliveryAreas.find(s.workArea()));
        int today = p.isEmpty() ? 0 : riders.deliveredSince(user.id(),
                LocalDate.now(clock.withZone(INDIA)).atStartOfDay(INDIA).toInstant());
        return new RiderProfile(u.id(), u.name(), u.phone(), p.isPresent(),
                p.map(StoredProfile::vehicleType).orElse(null),
                p.map(StoredProfile::vehicleNumber).orElse(null),
                p.map(StoredProfile::licenceNumber).map(RiderProfileService::last4).orElse(null),
                p.map(StoredProfile::workArea).orElse(null),
                area.map(Area::lat).orElse(null), area.map(Area::lng).orElse(null),
                p.map(StoredProfile::capacity).orElse(null), today);
    }

    public RiderTasks tasks(CurrentUser user) {
        return new RiderTasks(riders.activeTasks(user.id()));
    }

    private static String normalized(String raw) {
        if (raw == null) {
            return null;
        }
        String v = raw.replaceAll("[\\s-]", "").toUpperCase(Locale.ROOT);
        return v.isEmpty() ? null : v;
    }

    private static String last4(String licence) {
        return licence.length() <= 4 ? licence : licence.substring(licence.length() - 4);
    }
}
