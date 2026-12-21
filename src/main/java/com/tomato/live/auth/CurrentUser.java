package com.tomato.live.auth;

import java.util.UUID;

/** Who is calling: taken from the verified JWT (subject = user id, "role" claim). */
public record CurrentUser(UUID id, Role role) {

    public boolean is(Role expected) {
        return role == expected;
    }

    public boolean isAdmin() {
        return role == Role.ADMIN;
    }
}
