package com.tomato.live.otp;

import com.tomato.live.otp.OtpDtos.LoginResult;
import com.tomato.live.otp.OtpDtos.OtpRequest;
import com.tomato.live.otp.OtpDtos.OtpSent;
import com.tomato.live.otp.OtpDtos.OtpVerify;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth/otp")
@Tag(name = "Auth")
public class OtpController {

    private final OtpService otp;

    public OtpController(OtpService otp) {
        this.otp = otp;
    }

    @PostMapping("/request")
    @Operation(summary = "Send a 6-digit login code to an Indian mobile number. In demo mode the code is returned as dev_otp.")
    public OtpSent request(@Valid @RequestBody OtpRequest body) {
        return otp.request(body.phone());
    }

    @PostMapping("/verify")
    @Operation(summary = "Check the code and log in. A new number becomes a customer account. Returns a JWT.")
    public LoginResult verify(@Valid @RequestBody OtpVerify body) {
        return otp.verify(body);
    }
}
