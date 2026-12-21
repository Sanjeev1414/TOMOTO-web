package com.tomato.live.auth;

import com.tomato.live.common.ApiException;
import com.tomato.live.common.AppProperties;
import com.tomato.live.otp.OtpDtos.Me;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Locale;

/** "Who am I?" for the app header after login. */
@RestController
@Tag(name = "Auth")
public class MeController {

    private final UserRepository users;
    private final AppProperties props;

    public MeController(UserRepository users, AppProperties props) {
        this.users = users;
        this.props = props;
    }

    @GetMapping("/api/me")
    @Operation(summary = "The logged-in user's profile")
    public Me me(CurrentUser user) {
        if (user.isAdmin()) {
            return new Me(user.id(), "admin", "Admin", null, props.adminEmail());
        }
        UserRepository.UserRow row = users.findById(user.id())
                .orElseThrow(() -> ApiException.unauthorized("INVALID_TOKEN", "Account no longer exists"));
        return new Me(row.id(), row.role().name().toLowerCase(Locale.ROOT), row.name(), row.phone(), row.email());
    }
}
