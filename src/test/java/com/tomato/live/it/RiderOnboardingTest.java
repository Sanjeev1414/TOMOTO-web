package com.tomato.live.it;

import com.tomato.live.testkit.Api;
import com.tomato.live.testkit.Api.Actor;
import com.tomato.live.testkit.Api.Response;
import com.tomato.live.testkit.IntegrationTest;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.time.Duration;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Step 15: delivery partners sign up in the app (OTP as a rider -> vehicle form) and deliver app orders. */
class RiderOnboardingTest extends IntegrationTest {

    private static final double LAT = 12.9719;
    private static final double LNG = 77.6412; // Indiranagar: the work area used below

    private Response login(String phone, String role) {
        String otp = api.post("/api/auth/otp/request", null, Map.of("phone", phone)).text("dev_otp");
        return api.post("/api/auth/otp/verify", null, Map.of("phone", phone, "otp", otp, "role", role));
    }

    private static Map<String, Object> bike() {
        return Map.of("name", "Ravi Kumar", "vehicle_type", "bike", "vehicle_number", "ka 01 ab 1234",
                "licence_number", "KA01-2019-0001234", "work_area", "Indiranagar");
    }

    /** OTP as a rider + the vehicle form. Returns the rider as an actor (id + token). */
    private Actor onboardedRider(String phone) {
        Response login = login(phone, "rider");
        Actor rider = new Actor(UUID.fromString(login.text("user_id")), login.text("token"));
        Api.require(api.post("/api/rider/onboarding", rider.token(), bike()), 200);
        return rider;
    }

    @Test
    void riderSignsUpWithOtpThenFillsTheVehicleForm() {
        Response login = login("91111 22222", "rider");
        assertThat(login.status()).isEqualTo(200);
        assertThat(login.text("role")).isEqualTo("rider");
        assertThat(login.body().get("profile_complete").asBoolean()).isFalse();
        String token = login.text("token");
        assertThat(api.get("/api/rider/me", token).body().get("onboarded").asBoolean()).isFalse();

        Response saved = api.post("/api/rider/onboarding", token, bike());
        assertThat(saved.status()).as(saved.body().toString()).isEqualTo(200);
        assertThat(saved.text("vehicle_type")).isEqualTo("BIKE");
        assertThat(saved.text("vehicle_number")).isEqualTo("KA01AB1234");
        assertThat(saved.body().get("capacity").asInt()).isEqualTo(2);
        assertThat(saved.text("licence_last4")).isEqualTo("1234");
        assertThat(saved.body().toString()).doesNotContain("KA0120190001234"); // full licence never leaves the server

        assertThat(api.post("/api/rider/onboarding", token, bike()).errorCode()).isEqualTo("ALREADY_ONBOARDED");
        clock.advance(Duration.ofSeconds(31));
        assertThat(login("91111 22222", "rider").body().get("profile_complete").asBoolean()).isTrue();
        // App riders join the demo pool but are never driven by the demo automation.
        assertThat(jdbc.sql("SELECT is_demo AND NOT automated FROM riders WHERE id = CAST(:id AS uuid)")
                .param("id", login.text("user_id")).query(Boolean.class).single()).isTrue();
    }

    @Test
    void vehicleRulesAreCheckedByTheServer() {
        String token = login("91111 33333", "rider").text("token");
        Map<String, Object> noNumber = Map.of("name", "A", "vehicle_type", "scooter", "licence_number", "KA0120190001234",
                "work_area", "Indiranagar");
        assertThat(api.post("/api/rider/onboarding", token, noNumber).errorCode()).isEqualTo("INVALID_VEHICLE_NUMBER");
        Map<String, Object> badArea = Map.of("name", "A", "vehicle_type", "cycle", "work_area", "Mumbai");
        assertThat(api.post("/api/rider/onboarding", token, badArea).errorCode()).isEqualTo("UNKNOWN_AREA");

        Response cycle = api.post("/api/rider/onboarding", token, Map.of("name", "A", "vehicle_type", "cycle", "work_area", "Domlur"));
        assertThat(cycle.status()).isEqualTo(200);
        assertThat(cycle.body().get("capacity").asInt()).isEqualTo(1); // a cycle carries one order
    }

    @Test
    void onePhoneIsEitherACustomerOrARider() {
        String phone = "91111 44444";
        assertThat(login(phone, "customer").status()).isEqualTo(200);
        clock.advance(Duration.ofSeconds(31));
        String otp = api.post("/api/auth/otp/request", null, Map.of("phone", phone)).text("dev_otp");
        Response asRider = api.post("/api/auth/otp/verify", null, Map.of("phone", phone, "otp", otp, "role", "rider"));
        assertThat(asRider.status()).isEqualTo(409);
        assertThat(asRider.errorCode()).isEqualTo("PHONE_REGISTERED_AS_OTHER_ROLE");
        // The code was not used up: the customer tab still works with it.
        Response asCustomer = api.post("/api/auth/otp/verify", null, Map.of("phone", phone, "otp", otp));
        assertThat(asCustomer.text("role")).isEqualTo("customer");
        assertThat(api.get("/api/rider/me", asCustomer.text("token")).status()).isEqualTo(403);
    }

    @Test
    void appRiderGetsAppOrdersBeforeDemoBotsAndNeverGradersOrders() throws Exception {
        Actor rider = onboardedRider("91111 55555");
        Api.require(api.post("/api/riders/" + rider.id() + "/location", rider.token(), Map.of("lat", LAT, "lng", LNG)), 202);

        // A graders' order right next to the app rider: it must never be offered to them.
        JsonNode graders = api.actors(0, 1, 1, LAT, LNG);
        api.readyOrder(Api.actor(graders.get("customers").get(0)), Api.actor(graders.get("restaurants").get(0)));

        // An app (demo) order, with an automated demo bot standing right at the restaurant.
        JsonNode a = api.actors(1, 1, 1, LAT, LNG);
        Actor restaurant = Api.actor(a.get("restaurants").get(0));
        Actor customer = Api.actor(a.get("customers").get(0));
        UUID bot = Api.actor(a.get("riders").get(0)).id();
        jdbc.sql("UPDATE restaurants SET is_demo = true WHERE id = :id").param("id", restaurant.id()).update();
        jdbc.sql("UPDATE riders SET is_demo = true, automated = true, batch_id = NULL WHERE id = :id").param("id", bot).update();
        jdbc.sql("UPDATE users SET batch_id = NULL WHERE id IN (:a, :b, :c)")
                .param("a", restaurant.id()).param("b", customer.id()).param("c", bot).update();
        String orderId = api.readyOrder(customer, restaurant);

        JsonNode offer = awaitOffer(rider, Duration.ofSeconds(5));
        assertThat(offer.get("order_id").asString()).isEqualTo(orderId); // the app order, not the graders' one
        Api.require(api.post("/api/riders/" + rider.id() + "/offers/" + offer.get("offer_id").asString() + "/accept",
                rider.token(), null), 200);

        JsonNode tasks = api.get("/api/rider/tasks", rider.token()).body().get("tasks");
        assertThat(tasks).hasSize(1);
        assertThat(tasks.get(0).get("status").asString()).isEqualTo("READY");
        Api.require(api.setStatus(rider, orderId, "PICKED_UP"), 200);
        Api.require(api.setStatus(rider, orderId, "DELIVERED"), 200);
        assertThat(api.get("/api/rider/tasks", rider.token()).body().get("tasks")).isEmpty();
        assertThat(api.get("/api/rider/me", rider.token()).body().get("delivered_today").asInt()).isEqualTo(1);
        assertThat(api.get("/api/ops/invariants", null).body().get("ok").asBoolean()).isTrue();
        assertThat(jdbc.sql("SELECT count(*) FROM offers WHERE rider_id = :r AND order_id <> CAST(:o AS uuid)")
                .param("r", rider.id()).param("o", orderId).query(Long.class).single()).isZero();
    }

    private JsonNode awaitOffer(Actor rider, Duration timeout) throws InterruptedException {
        long end = System.nanoTime() + timeout.toNanos();
        while (System.nanoTime() < end) {
            JsonNode offers = api.get("/api/riders/" + rider.id() + "/offers", rider.token()).body().get("offers");
            if (!offers.isEmpty()) {
                return offers.get(0);
            }
            Thread.sleep(50);
        }
        throw new AssertionError("no offer within " + timeout);
    }
}
