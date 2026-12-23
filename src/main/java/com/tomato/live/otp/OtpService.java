package com.tomato.live.otp;

import com.tomato.live.auth.AuthService;
import com.tomato.live.auth.JwtService;
import com.tomato.live.auth.Role;
import com.tomato.live.auth.UserRepository;
import com.tomato.live.auth.UserRepository.UserRow;
import com.tomato.live.common.ApiException;
import com.tomato.live.common.AppProperties;
import com.tomato.live.otp.OtpDtos.LoginResult;
import com.tomato.live.otp.OtpDtos.OtpSent;
import com.tomato.live.otp.OtpDtos.OtpVerify;
import com.tomato.live.otp.OtpRepository.OtpRow;
import com.tomato.live.profile.ProfileRepository;
import com.tomato.live.rider.RiderProfileRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Phone + OTP login.
 * Security rules: the code is random (SecureRandom), stored only as an HMAC with a server secret,
 * valid for 5 minutes, usable once, at most 5 wrong tries, and a new code needs a 30 s wait.
 */
@Service
public class OtpService {

    private static final Logger log = LoggerFactory.getLogger(OtpService.class);
    private static final String DEFAULT_NAME = "Tomato Foodie";
    private static final String DEFAULT_RIDER_NAME = "Tomato Partner";

    /** What happened inside the verify transaction; errors are thrown AFTER commit so attempts are saved. */
    private sealed interface Outcome permits Success, Failure {
    }

    private record Success(UserRow user, boolean newUser) implements Outcome {
    }

    private record Failure(HttpStatus status, String code, String message, Integer remaining) implements Outcome {
    }

    private final OtpRepository otps;
    private final UserRepository users;
    private final ProfileRepository profiles;
    private final RiderProfileRepository riderProfiles;
    private final JwtService jwt;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final AppProperties.Otp config;
    private final byte[] hmacKey;
    private final SecureRandom random = new SecureRandom();

    public OtpService(OtpRepository otps, UserRepository users, ProfileRepository profiles,
                      RiderProfileRepository riderProfiles, JwtService jwt,
                      TransactionTemplate tx, Clock clock, AppProperties props) {
        this.otps = otps;
        this.users = users;
        this.profiles = profiles;
        this.riderProfiles = riderProfiles;
        this.jwt = jwt;
        this.tx = tx;
        this.clock = clock;
        this.config = props.otp();
        this.hmacKey = ("otp:" + props.jwtSecret()).getBytes(StandardCharsets.UTF_8);
    }

    @Transactional
    public OtpSent request(String rawPhone) {
        String phone = PhoneNumber.normalize(rawPhone);
        Instant now = clock.instant();
        otps.lastSentAt(phone).ifPresent(last -> {
            long waited = Duration.between(last, now).toSeconds();
            if (waited < config.resendSeconds()) {
                long retryAfter = config.resendSeconds() - waited;
                throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "OTP_TOO_SOON",
                        "Please wait " + retryAfter + " s before asking for a new code",
                        Map.of("retry_after_seconds", retryAfter));
            }
        });
        String code = String.format(Locale.ROOT, "%06d", random.nextInt(1_000_000));
        otps.replace(phone, hash(phone, code), now, now.plusSeconds(config.ttlSeconds()));
        if (config.devMode()) {
            log.info("Demo OTP for {} is {}", PhoneNumber.mask(phone), code); // dev mode only, never in production
        }
        // Production: an SMS provider would send `code` here.
        return new OtpSent(phone, config.ttlSeconds(), config.resendSeconds(), config.devMode() ? code : null);
    }

    public LoginResult verify(OtpVerify req) {
        String phone = PhoneNumber.normalize(req.phone());
        Role wanted = "rider".equalsIgnoreCase(req.role()) ? Role.RIDER : Role.CUSTOMER;
        Outcome outcome = tx.execute(status -> check(phone, req.otp(), req.name(), wanted));
        if (outcome instanceof Failure f) {
            Map<String, Object> details = f.remaining() == null ? Map.of() : Map.of("attempts_left", f.remaining());
            throw new ApiException(f.status(), f.code(), f.message(), details);
        }
        Success s = (Success) outcome;
        UserRow u = s.user();
        return new LoginResult(u.id(), u.role().name().toLowerCase(Locale.ROOT), u.name(), u.phone(),
                jwt.issue(u.id(), u.role(), AuthService.TOKEN_TTL), AuthService.TOKEN_TTL.toSeconds(), s.newUser(),
                profileComplete(u));
    }

    /** Customers: profile set up. Riders: delivery-partner form submitted. */
    private boolean profileComplete(UserRow u) {
        return u.role() == Role.RIDER
                ? riderProfiles.exists(u.id())
                : profiles.find(u.id()).map(p -> p.profileComplete()).orElse(false);
    }

    /** Runs inside one transaction with the OTP row locked. */
    private Outcome check(String phone, String code, String name, Role wanted) {
        OtpRow row = otps.lockLatest(phone).orElse(null);
        if (row == null || clock.instant().isAfter(row.expiresAt())) {
            return new Failure(HttpStatus.UNAUTHORIZED, "OTP_EXPIRED", "The code has expired. Request a new one.", null);
        }
        if (row.attempts() >= config.maxAttempts()) {
            return new Failure(HttpStatus.TOO_MANY_REQUESTS, "OTP_LOCKED", "Too many wrong codes. Request a new one.", 0);
        }
        boolean matches = MessageDigest.isEqual(row.codeHash().getBytes(StandardCharsets.UTF_8),
                hash(phone, code).getBytes(StandardCharsets.UTF_8));
        if (!matches) {
            otps.incrementAttempts(row.id()); // committed, because we return instead of throwing
            return new Failure(HttpStatus.UNAUTHORIZED, "INVALID_OTP", "Wrong code",
                    config.maxAttempts() - row.attempts() - 1);
        }
        Optional<UserRow> existing = users.findByPhone(phone);
        if (existing.isPresent() && existing.get().role() != wanted) {
            // One phone = one account type. The code stays valid, so the user can switch tabs and verify again.
            return new Failure(HttpStatus.CONFLICT, "PHONE_REGISTERED_AS_OTHER_ROLE",
                    "This number is registered as a " + existing.get().role().name().toLowerCase(Locale.ROOT)
                            + ". Use the other login tab or another number.", null);
        }
        otps.delete(row.id()); // single use
        return existing
                .<Outcome>map(u -> new Success(u, false))
                .orElseGet(() -> {
                    UUID id = UUID.randomUUID();
                    String fallback = wanted == Role.RIDER ? DEFAULT_RIDER_NAME : DEFAULT_NAME;
                    String displayName = name == null || name.isBlank() ? fallback : name.trim();
                    users.insertPhoneUser(id, wanted, displayName, phone);
                    return new Success(users.findById(id).orElseThrow(), true);
                });
    }

    /** HMAC-SHA256(server secret, phone:code): a database leak does not reveal codes, and phone binds the code. */
    private String hash(String phone, String code) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(hmacKey, "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal((phone + ":" + code).getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HmacSHA256 unavailable", e);
        }
    }
}
