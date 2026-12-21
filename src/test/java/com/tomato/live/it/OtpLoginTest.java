package com.tomato.live.it;

import com.tomato.live.testkit.Api.Response;
import com.tomato.live.testkit.IntegrationTest;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Step 13: phone + OTP login (demo mode returns the code as dev_otp). */
class OtpLoginTest extends IntegrationTest {

    private static final String PHONE = "98765 43210";

    private String requestOtp(String phone) {
        Response r = api.post("/api/auth/otp/request", null, Map.of("phone", phone));
        assertThat(r.status()).as(r.body().toString()).isEqualTo(200);
        return r.text("dev_otp");
    }

    private Response verify(String phone, String otp) {
        return api.post("/api/auth/otp/verify", null, Map.of("phone", phone, "otp", otp, "name", "Asha"));
    }

    @Test
    void newNumberBecomesACustomerAndTheTokenWorks() {
        String otp = requestOtp(PHONE);
        assertThat(otp).matches("\\d{6}");

        Response login = verify(PHONE, otp);
        assertThat(login.status()).isEqualTo(200);
        assertThat(login.body().get("new_user").asBoolean()).isTrue();
        assertThat(login.text("role")).isEqualTo("customer");
        assertThat(login.text("phone")).isEqualTo("+919876543210");

        Response me = api.get("/api/me", login.text("token"));
        assertThat(me.text("name")).isEqualTo("Asha");
        assertThat(me.text("phone")).isEqualTo("+919876543210");
        // The code itself is never stored, only its HMAC.
        assertThat(jdbc.sql("SELECT count(*) FROM otp_codes WHERE code_hash = :c").param("c", otp)
                .query(Long.class).single()).isZero();
    }

    @Test
    void sameNumberLogsIntoTheSameAccountAndACodeWorksOnce() {
        String first = verify(PHONE, requestOtp(PHONE)).text("user_id");
        clock.advance(Duration.ofSeconds(31));
        String otp = requestOtp("+91-9876543210"); // other spelling, same number
        Response again = verify(PHONE, otp);
        assertThat(again.text("user_id")).isEqualTo(first);
        assertThat(again.body().get("new_user").asBoolean()).isFalse();

        Response reuse = verify(PHONE, otp);
        assertThat(reuse.status()).isEqualTo(401);
        assertThat(reuse.errorCode()).isEqualTo("OTP_EXPIRED");
    }

    @Test
    void fiveWrongCodesLockTheCode() {
        String otp = requestOtp(PHONE);
        String wrong = otp.equals("000000") ? "111111" : "000000";
        for (int i = 4; i >= 0; i--) {
            Response r = verify(PHONE, wrong);
            assertThat(r.status()).isEqualTo(401);
            assertThat(r.errorCode()).isEqualTo("INVALID_OTP");
            assertThat(r.body().path("error").path("details").path("attempts_left").asInt()).isEqualTo(i);
        }
        Response locked = verify(PHONE, otp); // even the right code is refused now
        assertThat(locked.status()).isEqualTo(429);
        assertThat(locked.errorCode()).isEqualTo("OTP_LOCKED");
    }

    @Test
    void codeExpiresAfterFiveMinutes() {
        String otp = requestOtp(PHONE);
        clock.advance(Duration.ofMinutes(5).plusSeconds(1));
        assertThat(verify(PHONE, otp).errorCode()).isEqualTo("OTP_EXPIRED");
    }

    @Test
    void resendNeedsThirtySeconds() {
        requestOtp(PHONE);
        Response tooSoon = api.post("/api/auth/otp/request", null, Map.of("phone", PHONE));
        assertThat(tooSoon.status()).isEqualTo(429);
        assertThat(tooSoon.errorCode()).isEqualTo("OTP_TOO_SOON");
        clock.advance(Duration.ofSeconds(31));
        assertThat(requestOtp(PHONE)).matches("\\d{6}");
    }

    @Test
    void invalidInput() {
        assertThat(api.post("/api/auth/otp/request", null, Map.of("phone", "12345")).errorCode()).isEqualTo("INVALID_PHONE");
        assertThat(api.post("/api/auth/otp/verify", null, Map.of("phone", PHONE, "otp", "12ab56")).status()).isEqualTo(400);
        assertThat(api.get("/api/me", null).status()).isEqualTo(401);
    }
}
