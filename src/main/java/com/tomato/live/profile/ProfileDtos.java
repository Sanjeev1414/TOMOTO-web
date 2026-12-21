package com.tomato.live.profile;

import com.fasterxml.jackson.annotation.JsonAlias;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.UUID;

public final class ProfileDtos {

    private ProfileDtos() {
    }

    public record AddressInput(
            @Pattern(regexp = "Home|Work|Other", message = "must be Home, Work or Other") String label,
            @NotBlank @Size(min = 5, max = 200) @JsonAlias({"address_line", "addressLine", "street"}) String line,
            @NotBlank @Size(max = 40) String area,
            // Optional "use my current location"; must be inside the service area.
            @DecimalMin("-90") @DecimalMax("90") Double lat,
            @DecimalMin("-180") @DecimalMax("180") Double lng) {
    }

    public record ProfileInput(
            @NotBlank @Size(min = 2, max = 60) String name,
            @Email @Size(max = 200) String email,
            @NotNull @Valid AddressInput address,
            @Pattern(regexp = "VEG|NON_VEG|ANY", message = "must be VEG, NON_VEG or ANY") @JsonAlias("foodPref") String foodPref) {
    }

    public record Address(String label, String line, String area, Double lat, Double lng) {
    }

    /** The profile as the app sees it. profileComplete = false means "show the setup screen". */
    public record Profile(UUID id, String role, String name, String phone, String email, Address address,
                          String foodPref, boolean profileComplete) {
    }
}
