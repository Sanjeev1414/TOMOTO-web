package com.tomato.live.auth;

import com.fasterxml.jackson.annotation.JsonAlias;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.UUID;

/** Request and response bodies for /api/auth. */
public final class AuthDtos {

    private AuthDtos() {
    }

    public record RegisterRequest(
            @NotBlank @Email @Size(max = 200) String email,
            // BCrypt only reads the first 72 bytes, so cap the length.
            @NotBlank @Size(min = 8, max = 72) String password,
            @NotBlank @Size(max = 100) String name,
            @NotBlank @Pattern(regexp = "(?i)customer|restaurant|rider", message = "must be customer, restaurant or rider") String role,
            @DecimalMin("-90") @DecimalMax("90") @JsonAlias("latitude") Double lat,
            @DecimalMin("-180") @DecimalMax("180") @JsonAlias({"lon", "longitude"}) Double lng,
            @Min(1) @Max(5) @JsonAlias("riderCapacity") Integer capacity) {
    }

    public record LoginRequest(@NotBlank @Size(max = 200) String email, @NotBlank @Size(max = 72) String password) {
    }

    public record TokenResponse(UUID userId, String role, String token, long expiresInSeconds) {
    }
}
