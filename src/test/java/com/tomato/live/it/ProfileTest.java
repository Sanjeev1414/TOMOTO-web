package com.tomato.live.it;

import com.tomato.live.testkit.Api;
import com.tomato.live.testkit.Api.Response;
import com.tomato.live.testkit.IntegrationTest;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Profile setup after the first OTP login. */
class ProfileTest extends IntegrationTest {

    private Response login(String phone) {
        String otp = api.post("/api/auth/otp/request", null, Map.of("phone", phone)).text("dev_otp");
        return api.post("/api/auth/otp/verify", null, Map.of("phone", phone, "otp", otp));
    }

    private Map<String, Object> profile(String name, String email, String area) {
        Map<String, Object> address = new HashMap<>(Map.of("label", "Home", "line", "Flat 4B, 12th Main Road", "area", area));
        Map<String, Object> body = new HashMap<>(Map.of("name", name, "address", address, "food_pref", "VEG"));
        if (email != null) {
            body.put("email", email);
        }
        return body;
    }

    @Test
    void newUserMustCompleteTheProfileThenItIsSaved() {
        Response login = login("9000000001");
        assertThat(login.body().get("profile_complete").asBoolean()).isFalse();
        String token = login.text("token");

        Response saved = api.send("PUT", "/api/me/profile", token, profile("Asha Rao", "Asha@Example.com", "koramangala"), Map.of());
        assertThat(saved.status()).as(saved.body().toString()).isEqualTo(200);
        assertThat(saved.body().get("profile_complete").asBoolean()).isTrue();
        assertThat(saved.text("email")).isEqualTo("asha@example.com");
        JsonNode address = saved.body().get("address");
        assertThat(address.get("area").asString()).isEqualTo("Koramangala");
        assertThat(address.get("lat").asDouble()).isEqualTo(12.9352); // server-owned area coordinates

        // Next login says the profile is complete.
        clock.advance(java.time.Duration.ofSeconds(31));
        assertThat(login("9000000001").body().get("profile_complete").asBoolean()).isTrue();
    }

    @Test
    void ordersAreDeliveredToTheSavedAddress() {
        String token = login("9000000002").text("token");
        api.send("PUT", "/api/me/profile", token, profile("Ravi", null, "HSR Layout"), Map.of());
        JsonNode a = api.actors(0, 1, 0, 12.93, 77.62);
        Api.Actor restaurant = Api.actor(a.get("restaurants").get(0));
        Response order = api.post("/api/orders", token, Map.of("restaurant_id", restaurant.id().toString()),
                Map.of("Idempotency-Key", "p1"));
        assertThat(order.body().get("dropoff").get("lat").asDouble()).isEqualTo(12.9116);
        assertThat(order.body().get("dropoff").get("lng").asDouble()).isEqualTo(77.6474);
    }

    @Test
    void validationAndServiceArea() {
        String token = login("9000000003").text("token");
        Response unknownArea = api.send("PUT", "/api/me/profile", token, profile("Ravi", null, "Mysuru"), Map.of());
        assertThat(unknownArea.status()).isEqualTo(400);
        assertThat(unknownArea.errorCode()).isEqualTo("UNKNOWN_AREA");

        Map<String, Object> far = profile("Ravi", null, "Indiranagar");
        ((Map<String, Object>) far.get("address")).putAll(Map.of("lat", 19.07, "lng", 72.87)); // Mumbai
        assertThat(api.send("PUT", "/api/me/profile", token, far, Map.of()).errorCode()).isEqualTo("OUTSIDE_SERVICE_AREA");

        Response bad = api.send("PUT", "/api/me/profile", token, profile("R", "not-an-email", "Indiranagar"), Map.of());
        assertThat(bad.status()).isEqualTo(400);
        assertThat(bad.body().path("error").path("details").path("fields").has("name")).isTrue();
        assertThat(bad.body().path("error").path("details").path("fields").has("email")).isTrue();
    }

    @Test
    void emailCannotBeShared() {
        String first = login("9000000004").text("token");
        String second = login("9000000005").text("token");
        api.send("PUT", "/api/me/profile", first, profile("One", "same@example.com", "Indiranagar"), Map.of());
        Response clash = api.send("PUT", "/api/me/profile", second, profile("Two", "same@example.com", "Indiranagar"), Map.of());
        assertThat(clash.status()).isEqualTo(409);
        assertThat(clash.errorCode()).isEqualTo("EMAIL_TAKEN");
    }

    @Test
    void areasArePublic() {
        Response r = api.get("/api/areas", null);
        assertThat(r.status()).isEqualTo(200);
        List<String> names = new java.util.ArrayList<>();
        r.body().get("areas").forEach(n -> names.add(n.get("name").asString()));
        assertThat(names).contains("Indiranagar", "Koramangala", "Whitefield");
    }
}
