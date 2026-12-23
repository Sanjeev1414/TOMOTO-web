package com.tomato.live.auth;

import com.tomato.live.auth.AuthDtos.LoginRequest;
import com.tomato.live.auth.AuthDtos.RegisterRequest;
import com.tomato.live.auth.AuthDtos.TokenResponse;
import com.tomato.live.common.ApiException;
import com.tomato.live.common.AppProperties;
import com.tomato.live.dispatch.RiderRepository;
import com.tomato.live.restaurant.RestaurantRepository;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** Register and login. The admin is not in the database; it comes from ADMIN_EMAIL / ADMIN_PASSWORD. */
@Service
public class AuthService {

    public static final Duration TOKEN_TTL = Duration.ofHours(12);
    private static final int DEFAULT_PREP_MINUTES = 15;
    private static final int DEFAULT_RIDER_CAPACITY = 2;

    private final UserRepository users;
    private final RestaurantRepository restaurants;
    private final RiderRepository riders;
    private final PasswordEncoder passwords;
    private final JwtService jwt;
    private final AppProperties props;
    /** Used so that "unknown email" takes as long as "wrong password" (no user enumeration by timing). */
    private final String dummyHash;

    public AuthService(UserRepository users, RestaurantRepository restaurants, RiderRepository riders,
                       PasswordEncoder passwords, JwtService jwt, AppProperties props) {
        this.users = users;
        this.restaurants = restaurants;
        this.riders = riders;
        this.passwords = passwords;
        this.jwt = jwt;
        this.props = props;
        this.dummyHash = passwords.encode("dummy-password-for-timing");
    }

    @Transactional
    public TokenResponse register(RegisterRequest req) {
        Role role = Role.valueOf(req.role().toUpperCase(Locale.ROOT));
        if (role == Role.RESTAURANT && (req.lat() == null || req.lng() == null)) {
            throw ApiException.badRequest("VALIDATION_ERROR", "A restaurant needs lat and lng");
        }
        UUID id = UUID.randomUUID();
        String email = req.email().trim().toLowerCase(Locale.ROOT);
        try {
            users.insertAll(List.of(new UserRepository.NewUser(id, role, email, passwords.encode(req.password()),
                    req.name().trim(), req.lat(), req.lng(), null)));
        } catch (DuplicateKeyException e) {
            throw ApiException.conflict("EMAIL_TAKEN", "An account with this email already exists");
        }
        if (role == Role.RESTAURANT) {
            restaurants.insertAllWithDefaultMenu(List.of(id), DEFAULT_PREP_MINUTES);
        } else if (role == Role.RIDER) {
            int capacity = req.capacity() == null ? DEFAULT_RIDER_CAPACITY : req.capacity();
            riders.insertAll(List.of(id), capacity, null);
        }
        return token(id, role);
    }

    public TokenResponse login(LoginRequest req) {
        String email = req.email().trim().toLowerCase(Locale.ROOT);
        if (isAdmin(email, req.password())) {
            return token(adminId(email), Role.ADMIN);
        }
        var user = users.findByEmail(email);
        String hash = user.map(UserRepository.UserRow::passwordHash).orElse(dummyHash);
        boolean matches = hash != null && passwords.matches(req.password(), hash);
        if (user.isEmpty() || !matches) {
            throw ApiException.unauthorized("INVALID_CREDENTIALS", "Email or password is wrong");
        }
        return token(user.get().id(), user.get().role());
    }

    private boolean isAdmin(String email, String password) {
        // Trim: values pasted into a hosting dashboard often carry an invisible space or newline.
        String adminPassword = props.adminPassword() == null ? "" : props.adminPassword().strip();
        if (adminPassword.isEmpty() || props.adminEmail() == null) {
            return false; // admin login disabled until ADMIN_PASSWORD is set
        }
        return constantTimeEquals(email, props.adminEmail().strip().toLowerCase(Locale.ROOT))
                & constantTimeEquals(password, adminPassword);
    }

    static UUID adminId(String email) {
        return UUID.nameUUIDFromBytes(("admin:" + email).getBytes(StandardCharsets.UTF_8));
    }

    private static boolean constantTimeEquals(String a, String b) {
        return MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
    }

    private TokenResponse token(UUID id, Role role) {
        return new TokenResponse(id, role.name().toLowerCase(Locale.ROOT), jwt.issue(id, role, TOKEN_TTL),
                TOKEN_TTL.toSeconds());
    }
}
