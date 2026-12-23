package com.tomato.live.otp;

import com.fasterxml.jackson.annotation.JsonAlias;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.UUID;

public final class OtpDtos {

    private OtpDtos() {
    }

    public record OtpRequest(@NotBlank @Size(max = 20) @JsonAlias({"mobile", "phone_number", "phoneNumber"}) String phone) {
    }

    /**
     * devOtp is only filled when OTP_DEV_MODE=true (no SMS provider in the demo); in production it is null
     * and the code would go out by SMS instead.
     */
    public record OtpSent(String phone, int expiresInSeconds, int resendAfterSeconds, String devOtp) {
    }

    public record OtpVerify(
            @NotBlank @Size(max = 20) @JsonAlias({"mobile", "phone_number", "phoneNumber"}) String phone,
            @NotBlank @Pattern(regexp = "\\d{6}", message = "must be 6 digits") @JsonAlias({"code", "otp_code"}) String otp,
            @Size(max = 100) String name,
            @Pattern(regexp = "(?i)customer|rider", message = "must be customer or rider") String role) {
    }

    /** profileComplete = false: the app shows the "complete your profile" screen before anything else. */
    public record LoginResult(UUID userId, String role, String name, String phone, String token,
                              long expiresInSeconds, boolean newUser, boolean profileComplete) {
    }
}
