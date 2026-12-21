package com.tomato.live.auth;

import com.tomato.live.auth.AuthDtos.LoginRequest;
import com.tomato.live.auth.AuthDtos.RegisterRequest;
import com.tomato.live.auth.AuthDtos.TokenResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
@Tag(name = "Auth")
public class AuthController {

    private final AuthService auth;

    public AuthController(AuthService auth) {
        this.auth = auth;
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Register a customer, restaurant or rider. Returns a JWT.")
    public TokenResponse register(@Valid @RequestBody RegisterRequest body) {
        return auth.register(body);
    }

    @PostMapping("/login")
    @Operation(summary = "Log in (also admin, configured by ADMIN_EMAIL / ADMIN_PASSWORD). Returns a JWT.")
    public TokenResponse login(@Valid @RequestBody LoginRequest body) {
        return auth.login(body);
    }
}
